package zed.rainxch.core.data.scheduling

import kotlinx.coroutines.runBlocking
import zed.rainxch.core.data.repository.RateLimitRepositoryImpl
import zed.rainxch.core.domain.model.error.RateLimitInfo
import zed.rainxch.core.domain.model.error.RateLimitResource
import zed.rainxch.core.domain.scheduling.TaskDemand
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock

class RateLimitThreeSlotIsolationTest {
    @Test
    fun search_rate_limit_in_gateway_and_repository_never_blocks_core_or_graphql() =
        runBlocking<Unit> {
            val nowWallMs = Clock.System.now().toEpochMilliseconds()
            val futureResetSec = (nowWallMs / 1_000L) + 120L
            val clock = FakeMonotonicClock(initialMonotonicMs = 10_000L, initialWallMs = nowWallMs)
            val rateLimitRepo = RateLimitRepositoryImpl()
            val tokenStore = FakeTokenStore("gho_active")
            val credentials = CredentialGenerationTracker(tokenStore, FakeHostTokenRepository())
            val cooldownSource = DefaultEgressCooldownSource(rateLimitRepo, credentials, clock)
            val gateway = DefaultNetworkGateway(cooldownSource = cooldownSource, monotonicClock = clock)

            val searchGroup = gateway.githubCredentialGroup(RateLimitResource.SEARCH)
            val coreGroup = gateway.githubCredentialGroup(RateLimitResource.CORE)
            val graphqlGroup = gateway.githubCredentialGroup(RateLimitResource.GRAPHQL)
            assertTrue(searchGroup.startsWith("github-search:auth#"))
            assertTrue(coreGroup.startsWith("github-core:auth#"))
            assertTrue(graphqlGroup.startsWith("github-graphql:auth#"))

            rateLimitRepo.updateRateLimit(
                RateLimitInfo(
                    limit = 30,
                    remaining = 0,
                    resetTimestamp = futureResetSec,
                    resource = "search",
                    retryAfterSeconds = 120L,
                ),
                notifyExhausted = true,
            )
            val searchEgress = githubEgress(searchGroup, "github-search")
            gateway.reportSignal(
                egress = searchEgress,
                signal = AdapterSignal.RateLimited(retryAfterSeconds = 120L),
                context = attemptContext("search-1"),
            )

            assertTrue(rateLimitRepo.isCurrentlyLimited(RateLimitResource.SEARCH))
            assertFalse(rateLimitRepo.isCurrentlyLimited(RateLimitResource.CORE))
            assertFalse(rateLimitRepo.isCurrentlyLimited())
            assertEquals(0L, cooldownSource.hostCooldownUntilMs("api.github.com", clock.nowMs()))
            assertTrue(cooldownSource.activeCooldownExpiriesMs(clock.nowMs()).isNotEmpty())

            val searchAdmission = gateway.admit(searchEgress, attemptContext("search-2"))
            assertIs<NetworkGateway.Admission.FailFast>(searchAdmission)

            val coreAdmission = gateway.admit(githubEgress(coreGroup, "api.github.com"), attemptContext("core-1"))
            val coreGrant = assertIs<NetworkGateway.Admission.Grant>(coreAdmission)
            gateway.release(coreGrant.lease)

            val graphqlAdmission = gateway.admit(githubEgress(graphqlGroup, "github-graphql"), attemptContext("gql-1"))
            val graphqlGrant = assertIs<NetworkGateway.Admission.Grant>(graphqlAdmission)
            gateway.release(graphqlGrant.lease)
        }

    @Test
    fun clear_non_account_cooldowns_clears_only_backend_and_preserves_authenticated_github_slots() {
        val clock = FakeMonotonicClock(initialMonotonicMs = 5_000L, initialWallMs = 1_700_000_000_000L)
        val rateLimitRepo = RateLimitRepositoryImpl()
        val tokenStore = FakeTokenStore("gho_auth_user")
        val credentials = CredentialGenerationTracker(tokenStore, FakeHostTokenRepository())
        val cooldownSource = DefaultEgressCooldownSource(rateLimitRepo, credentials, clock)

        rateLimitRepo.updateRateLimit(
            RateLimitInfo(limit = 5000, remaining = 0, resetTimestamp = 1_700_000_300L, resource = "core"),
        )
        rateLimitRepo.updateRateLimit(
            RateLimitInfo(limit = 5000, remaining = 0, resetTimestamp = 1_700_000_300L, resource = "graphql"),
        )
        rateLimitRepo.updateRateLimit(
            RateLimitInfo(limit = 100, remaining = 0, resetTimestamp = 1_700_000_120L, resource = "backend"),
        )

        val coreEgress = githubEgress(credentials.githubCredentialGroup(RateLimitResource.CORE), "api.github.com")
        val graphqlEgress = githubEgress(credentials.githubCredentialGroup(RateLimitResource.GRAPHQL), "github-graphql")
        val backendEgress =
            NetworkEgress(
                host = UpdateEgress.BACKEND_HOST,
                credentialGroup = "backend",
                source = NetworkSource.Browse,
                trafficClass = NetworkTrafficClass.InteractiveUi,
                sourceKey = "backend",
            )

        assertNotNull(cooldownSource.activeCooldownFor(coreEgress, clock.nowMs()))
        assertNotNull(cooldownSource.activeCooldownFor(graphqlEgress, clock.nowMs()))
        assertNotNull(cooldownSource.activeCooldownFor(backendEgress, clock.nowMs()))

        cooldownSource.clearNonAccountCooldowns()

        assertNull(rateLimitRepo.getRateLimit(RateLimitResource.BACKEND))
        assertNull(cooldownSource.activeCooldownFor(backendEgress, clock.nowMs()))
        assertNotNull(cooldownSource.activeCooldownFor(coreEgress, clock.nowMs()))
        assertNotNull(cooldownSource.activeCooldownFor(graphqlEgress, clock.nowMs()))

        credentials.applyGithubToken("gho_rotated_token")
        val nextGraphqlEgress = githubEgress(credentials.githubCredentialGroup(RateLimitResource.GRAPHQL), "github-graphql")
        assertNull(cooldownSource.activeCooldownFor(nextGraphqlEgress, clock.nowMs()))
    }

    private fun githubEgress(
        credentialGroup: String,
        sourceKey: String,
    ): NetworkEgress =
        NetworkEgress(
            host = "api.github.com",
            credentialGroup = credentialGroup,
            source = NetworkSource.Search,
            trafficClass = NetworkTrafficClass.InteractiveUi,
            sourceKey = sourceKey,
        )

    private fun attemptContext(opId: String): NetworkAttemptContext =
        NetworkAttemptContext(
            operationId = opId,
            owner = "RateLimitTest",
            demand = TaskDemand.ForegroundNeeded,
            userInitiated = true,
        )
}
