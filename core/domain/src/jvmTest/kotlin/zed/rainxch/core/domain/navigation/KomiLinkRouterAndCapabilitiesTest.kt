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
    fun resolves_github_and_forgejo_api_urls_without_leaking_raw_json() {
        assertEquals(
            KomiResolvedTarget.Issue(null, "kurikomi-labs", "komi-store", 1370),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/issues/1370"),
        )
        assertEquals(
            KomiResolvedTarget.PullRequest(null, "kurikomi-labs", "komi-store", 1223),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/pulls/1223"),
        )
        assertEquals(
            KomiResolvedTarget.Release(null, "kurikomi-labs", "komi-store", "v1.9.4"),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/releases/tags/v1.9.4"),
        )
        assertEquals(
            KomiResolvedTarget.Release(null, "kurikomi-labs", "komi-store", ""),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/releases/987654321"),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("https://github.com/kurikomi-labs/komi-store/commit/abcdef1"),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/commits/abcdef1"),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("https://github.com/kurikomi-labs/komi-store/discussions/88"),
            KomiLinkRouter.resolve("https://api.github.com/repos/kurikomi-labs/komi-store/discussions/88"),
        )
        assertEquals(
            KomiResolvedTarget.Repository(null, "repos", "demo"),
            KomiLinkRouter.resolve("https://github.com/repos/demo"),
        )
    }

    @Test
    fun preserves_custom_ports_and_ipv6_hosts_for_forgejo_api_and_inbox_threads() {
        assertEquals(
            KomiResolvedTarget.Issue("git.local", "team", "app", 9),
            KomiLinkRouter.resolve(
                "http://git.local:3000/api/v1/repos/team/app/issues/9",
                customForgeHosts = setOf("git.local"),
            ),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("http://git.local:3000/team/app/commit/1234abcd"),
            KomiLinkRouter.resolve(
                "http://git.local:3000/api/v1/repos/team/app/commits/1234abcd",
                customForgeHosts = setOf("git.local"),
            ),
        )
        assertEquals(
            KomiResolvedTarget.ExternalBrowser("http://[::1]:3000/team/app/commit/1234abcd"),
            KomiLinkRouter.resolve(
                "http://[::1]:3000/api/v1/repos/team/app/commits/1234abcd",
                customForgeHosts = setOf("::1"),
            ),
        )
        assertEquals(
            KomiResolvedTarget.PullRequest("git.corp.internal", "alice", "core", 77),
            KomiLinkRouter.resolveInboxThread(
                host = "git.corp.internal",
                repoOwner = "alice",
                repoName = "core",
                subjectType = "PullRequest",
                subjectUrl = "https://git.corp.internal/api/v1/repos/alice/core/pulls/77",
            ),
        )
        assertEquals(
            KomiResolvedTarget.Repository(null, "owner", "ci-repo"),
            KomiLinkRouter.resolveInboxThread(
                host = "github.com",
                repoOwner = "owner",
                repoName = "ci-repo",
                subjectType = "CheckSuite",
                subjectUrl = null,
                latestCommentUrl = null,
            ),
        )
        assertEquals(
            KomiResolvedTarget.Release(null, "owner", "rel-repo", ""),
            KomiLinkRouter.resolveInboxThread(
                host = "github.com",
                repoOwner = "owner",
                repoName = "rel-repo",
                subjectType = "Release",
                subjectUrl = null,
            ),
        )
        assertEquals(
            "https://github.com/owner/app/releases/123456",
            KomiLinkRouter.normalizeInboxSubjectUrl("https://api.github.com/repos/owner/app/releases/123456"),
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
