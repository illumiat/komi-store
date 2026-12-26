package zed.rainxch.core.domain.update

import zed.rainxch.core.domain.model.installation.observeExternalInstall
import zed.rainxch.core.domain.model.installation.testInstalledApp
import zed.rainxch.core.domain.model.update.UpdateAvailability
import zed.rainxch.core.domain.utils.VersionMath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull

class UnboundHashCatcherVerdictTest {
    private val digestV2 = "sha256:${"2".repeat(64)}"
    private val digestV3 = "sha256:${"3".repeat(64)}"
    private val matcher =
        object : AssetPlatformMatcher {
            override fun isInstallable(assetName: String): Boolean = assetName.endsWith(".apk")

            override fun choosePrimary(candidates: List<AssetCandidate>): AssetCandidate? = candidates.firstOrNull()
        }

    private fun release(
        id: Long,
        tag: String,
        assetId: Long,
        digest: String?,
        publishedAt: String,
    ): ReleaseCandidate {
        val publishedAtMs = VersionMath.parsePublishedAtToInstant(publishedAt)!!.toEpochMilliseconds()
        return ReleaseCandidate(
            id = id,
            tagName = tag,
            name = tag,
            description = null,
            isPrerelease = false,
            isEffectivelyPreRelease = false,
            effectivePublishedAt = publishedAt,
            effectivePublishedAtEpochMs = publishedAtMs,
            assets =
                listOf(
                    AssetCandidate(
                        id = assetId,
                        name = "app-$tag.apk",
                        contentType = "application/vnd.android.package-archive",
                        downloadUrl = "https://example.invalid/app-$tag.apk",
                        downloadSize = 4_096L,
                        downloadDigest = digest,
                        artifactSize = 4_096L,
                        artifactDigest = digest,
                    ),
                ),
        )
    }

    @Test
    fun unbound_forgotten_version_name_bump_triggers_hash_catcher_and_prevents_false_update() {
        val latest = release(20L, "v2.0.0", 201L, digestV2, "2026-12-25T00:00:00Z")
        val batch =
            ObservationBatch(
                batchId = "forgot-bump",
                observedAtMonotonicMs = 1L,
                sourceProfile = SourceContractProfile.githubDirect(),
                releases = listOf(latest),
            )
        val app =
            testInstalledApp(
                installedVersion = "1.9.0",
                installedVersionName = "1.9.0",
                installedVersionCode = 19L,
                latestVersion = null,
                isUpdateAvailable = false,
            )
        val input =
            UpdateEvaluationInput(
                app = app,
                binding = InstallBindingState.Unbound,
                systemVersionCode = 19L,
                systemLastUpdateTimeMs = 25_000L,
                canReadInstalledFile = true,
            )
        val narrowed = ScopeNarrower.narrow(batch, input, matcher)

        val first = UpdateArbiter.decide(narrowed, input)
        assertIs<ArbiterDecision.NeedsLocalProbe>(first)

        val probe =
            LocalProbeResult(
                localDigest = digestV2,
                localSize = 4_096L,
                claimedRelease = latest,
                claimedAsset = latest.assets.single(),
                observedInstalledAt = 25_000L,
            )
        val boundInput =
            input.copy(
                binding = InstallBindingState.VerifiedBound(20L, 201L, digestV2, "2026-12-25T00:00:00Z", 25_000L),
            )
        val final = assertIs<ArbiterDecision.Final>(UpdateArbiter.decide(narrowed, boundInput, probe))
        assertEquals(UpdateAvailability.UpToDate, final.result.availability)
        assertEquals(20L, final.claimedInstall?.release?.id)
    }

    @Test
    fun unbound_heterogeneous_date_tag_vs_semver_triggers_hash_catcher_and_identifies_real_update() {
        val oldDateRelease = release(10L, "2026.12.20", 101L, digestV2, "2026-12-20T00:00:00Z")
        val newDateRelease = release(20L, "2026.12.25", 201L, digestV3, "2026-12-25T00:00:00Z")
        val batch =
            ObservationBatch(
                batchId = "hetero-tag",
                observedAtMonotonicMs = 1L,
                sourceProfile = SourceContractProfile.githubDirect(),
                releases = listOf(newDateRelease, oldDateRelease),
            )
        val app =
            testInstalledApp(
                installedVersion = "1.4.0",
                installedVersionName = "1.4.0",
                installedVersionCode = 14L,
                latestVersion = null,
                isUpdateAvailable = false,
            )
        val input =
            UpdateEvaluationInput(
                app = app,
                binding = InstallBindingState.Unbound,
                systemVersionCode = 14L,
                systemLastUpdateTimeMs = 12_000L,
                canReadInstalledFile = true,
            )
        val narrowed = ScopeNarrower.narrow(batch, input, matcher)

        assertIs<ArbiterDecision.NeedsLocalProbe>(UpdateArbiter.decide(narrowed, input))

        val claimedProbe =
            LocalProbeResult(
                localDigest = digestV2,
                localSize = 4_096L,
                claimedRelease = oldDateRelease,
                claimedAsset = oldDateRelease.assets.single(),
                bytesProvenDifferent = true,
                observedInstalledAt = 12_000L,
            )
        val boundInput =
            input.copy(
                binding = InstallBindingState.VerifiedBound(10L, 101L, digestV2, "2026-12-20T00:00:00Z", 12_000L),
            )
        val final = assertIs<ArbiterDecision.Final>(UpdateArbiter.decide(narrowed, boundInput, claimedProbe))
        assertEquals(UpdateAvailability.UpdateAvailable, final.result.availability)
        assertEquals(10L, final.claimedInstall?.release?.id)
    }

    @Test
    fun local_digest_only_promotes_in_memory_without_disk_probe_and_offline_projection_clears_when_matching_latest() {
        val oldRelease = release(10L, "2026.12.20", 101L, digestV2, "2026-12-20T00:00:00Z")
        val newRelease = release(20L, "2026.12.25", 201L, digestV3, "2026-12-25T00:00:00Z")
        val batch =
            ObservationBatch(
                batchId = "mem-claim",
                observedAtMonotonicMs = 1L,
                sourceProfile = SourceContractProfile.githubDirect(),
                releases = listOf(newRelease, oldRelease),
            )
        val app =
            testInstalledApp(
                installedVersion = "1.4.0",
                installedVersionName = "1.4.0",
                installedVersionCode = 14L,
                latestVersion = "2026.12.25",
                latestVersionCode = null,
                isUpdateAvailable = true,
            ).copy(
                latestAssetDigest = digestV3,
                boundAt = 15_000L,
            )
        val externalLatest =
            app.observeExternalInstall(
                versionName = "1.4.0",
                versionCode = 14L,
                installedAt = 16_000L,
                localOnlyDigest = digestV3,
            )
        assertEquals(digestV3, externalLatest.installedAssetDigest)
        assertFalse(externalLatest.isUpdateAvailable)

        val localOnlyInput =
            UpdateEvaluationInput(
                app = app.copy(installedAssetDigest = digestV2),
                binding = InstallBindingState.LocalDigestOnly(localDigest = digestV2),
                systemVersionCode = 14L,
                systemLastUpdateTimeMs = 15_000L,
                canReadInstalledFile = false,
            )
        val narrowed = ScopeNarrower.narrow(batch, localOnlyInput, matcher)
        val decision = assertIs<ArbiterDecision.Final>(UpdateArbiter.decide(narrowed, localOnlyInput))
        assertEquals(UpdateAvailability.UpdateAvailable, decision.result.availability)
        val claimed = assertNotNull(decision.claimedInstall)
        assertEquals(10L, claimed.release.id)
        assertEquals(101L, claimed.asset.id)
        assertEquals(digestV2, claimed.localDigest)
    }
}
