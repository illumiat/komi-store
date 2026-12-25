package zed.rainxch.core.domain.navigation

import zed.rainxch.core.domain.model.account.github.ForgeCapabilityGuard
import zed.rainxch.core.domain.model.account.github.RepoPermissions
import zed.rainxch.core.domain.repository.RepoEntityKey
import zed.rainxch.core.domain.repository.SharedEntityStateBus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KomiLinkRouterAndCapabilitiesTest {
    @Test
    fun resolves_github_codeberg_and_custom_forgejo_entities() {
        val customHosts = setOf("git.example.org")

        assertEquals(
            KomiResolvedTarget.Repository(null, "owner", "app"),
            KomiLinkRouter.resolve("https://github.com/owner/app"),
        )
        assertEquals(
            KomiResolvedTarget.Release(null, "owner", "app", "v1.2.0"),
            KomiLinkRouter.resolve("https://github.com/owner/app/releases/tag/v1.2.0"),
        )
        assertEquals(
            KomiResolvedTarget.Issue(null, "owner", "app", 42),
            KomiLinkRouter.resolve("https://github.com/owner/app/issues/42"),
        )
        assertEquals(
            KomiResolvedTarget.PullRequest("codeberg.org", "alice", "tool", 17),
            KomiLinkRouter.resolve("https://codeberg.org/alice/tool/pulls/17"),
        )
        assertEquals(
            KomiResolvedTarget.CodePath("git.example.org", "bob", "repo", "main", "src/App.kt", isTree = false),
            KomiLinkRouter.resolve("https://git.example.org/bob/repo/src/branch/main/src/App.kt", customHosts),
        )
        assertEquals(
            KomiResolvedTarget.CodePath(null, "owner", "app", "v2", "docs/guide.md", isTree = false),
            KomiLinkRouter.resolve("https://github.com/owner/app/blob/v2/docs/guide.md"),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("https://example.com/blog"),
            KomiLinkRouter.resolve("https://example.com/blog", customHosts),
        )
    }

    @Test
    fun resolves_short_issue_refs_and_relative_paths_against_context() {
        val ctx = KomiLinkContext(sourceHost = "codeberg.org", owner = "alice", repo = "tool", defaultBranch = "dev")

        assertEquals(
            KomiResolvedTarget.Issue("codeberg.org", "alice", "tool", 123),
            KomiLinkRouter.resolve("#123", context = ctx),
        )
        assertEquals(
            KomiResolvedTarget.CodePath("codeberg.org", "alice", "tool", "dev", "docs/README.md", isTree = false),
            KomiLinkRouter.resolve("./docs/README.md", context = ctx),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("../escape.md"),
            KomiLinkRouter.resolve("../escape.md", context = ctx),
        )
    }

    @Test
    fun capability_guard_and_optimistic_star_bus_prevent_stale_rollback() {
        assertFalse(ForgeCapabilityGuard.canUploadDirectUserAttachment(RepoPermissions(push = false, pull = true)))
        assertTrue(ForgeCapabilityGuard.canUploadDirectUserAttachment(RepoPermissions(push = true)))
        assertTrue(ForgeCapabilityGuard.canToggleIssueState(authorLogin = "Alice", viewerLogin = "alice"))
        assertFalse(ForgeCapabilityGuard.canToggleIssueState(authorLogin = "bob", viewerLogin = "alice"))
        assertTrue(
            ForgeCapabilityGuard.canToggleIssueState(
                authorLogin = "bob",
                viewerLogin = "alice",
                permissions = RepoPermissions(triage = true),
            ),
        )

        val bus = SharedEntityStateBus()
        val key = RepoEntityKey.of(sourceHost = null, owner = "Owner", repo = "Repo")
        val first = bus.applyOptimisticStar(key, isStarred = true, stargazersCount = 11)
        val second = bus.applyOptimisticStar(key, isStarred = false, stargazersCount = 10)

        assertFalse(bus.rollbackIfLatest(key, first.mutationSeq, previous = null))
        assertEquals(false, bus.currentOverride(key)?.isStarred)
        assertEquals(10, bus.currentOverride(key)?.stargazersCount)

        assertTrue(bus.rollbackIfLatest(key, second.mutationSeq, previous = first))
        assertEquals(true, bus.currentOverride(key)?.isStarred)
        assertEquals(11, bus.currentOverride(key)?.stargazersCount)
    }
}
