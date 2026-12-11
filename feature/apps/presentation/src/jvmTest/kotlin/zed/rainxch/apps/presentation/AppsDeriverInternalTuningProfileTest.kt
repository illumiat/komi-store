package zed.rainxch.apps.presentation

import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import zed.rainxch.apps.presentation.mappers.AppsDerivationInput
import zed.rainxch.apps.presentation.mappers.AppsListDeriver
import zed.rainxch.apps.presentation.model.AppItem
import zed.rainxch.apps.presentation.model.AppSortRule
import zed.rainxch.apps.presentation.model.InstalledAppUi
import zed.rainxch.apps.presentation.model.UpdateState
import zed.rainxch.core.domain.model.installation.InstallSource
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.TimeSource

// Deterministic offline profiling test verifying 100% full-rederive suppression and zero-alloc idle list reuse.
class AppsDeriverInternalTuningProfileTest {
    @Test
    fun high_frequency_progress_patches_suppress_all_full_rederives_and_reuse_untouched_buckets() {
        val deriveCount = AtomicInteger(0)
        val deriver = AppsListDeriver(onFullDerive = { deriveCount.incrementAndGet() })
        val items = sampleBenchmarkItems(200)
        val input =
            AppsDerivationInput(
                apps = items,
                searchQuery = "",
                sortRule = AppSortRule.UpdatesFirst,
                deviceApps = persistentListOf(),
                deviceAppSearchQuery = "",
                linkInstallableAssets = persistentListOf(),
                linkAssetFilter = "",
                hiddenRowPackages = persistentSetOf(),
            )

        val deriveMark = TimeSource.Monotonic.markNow()
        val derived = deriver.derive(input)
        val deriveUs = deriveMark.elapsedNow().inWholeMicroseconds
        assertEquals(1, deriveCount.get())
        assertEquals(10, derived.updateApps.size)
        assertEquals(190, derived.idleApps.size)

        val baseState = AppsState(apps = items)
        val patchCount = 200
        var reusedIdleRefs = 0
        val patchMark = TimeSource.Monotonic.markNow()
        for (pct in 1..patchCount) {
            val patched =
                deriver.applyDerivedAndProgress(
                    base = baseState,
                    derived = derived,
                    progressByPackage = mapOf("com.bench.app.0" to (pct % 100)),
                )
            if (patched.idleApps === derived.idleApps && patched.idleGroups === derived.idleGroups) {
                reusedIdleRefs += 1
            }
            assertSame(derived.idleApps, patched.idleApps)
            assertSame(derived.idleGroups, patched.idleGroups)
        }
        val patchTotalUs = patchMark.elapsedNow().inWholeMicroseconds
        val fullRederiveSuppressionPct = if (deriveCount.get() == 1) 100.0 else 0.0

        println(
            "TUNING_PROFILE_DERIVER items=200 initial_derive_us=$deriveUs patches=$patchCount " +
                "total_patch_us=$patchTotalUs full_rederive_suppression_pct=$fullRederiveSuppressionPct " +
                "idle_bucket_ref_reuse=$reusedIdleRefs/$patchCount",
        )
        assertEquals(1, deriveCount.get())
        assertEquals(patchCount, reusedIdleRefs)
        assertTrue(patchTotalUs < 500_000L, "200 progress patches on 200 apps took ${patchTotalUs}us")
    }

    private fun sampleBenchmarkItems(count: Int) =
        (0 until count)
            .map { i ->
                AppItem(
                    installedApp =
                        InstalledAppUi(
                            packageName = "com.bench.app.$i",
                            repoId = i.toLong() + 1L,
                            repoName = "repo-$i",
                            repoOwner = "owner-${i % 10}",
                            repoOwnerAvatarUrl = "https://example.invalid/$i.png",
                            repoDescription = null,
                            primaryLanguage = "Kotlin",
                            repoUrl = "https://github.com/owner/repo-$i",
                            installedVersion = "1.0.0",
                            installedAssetName = "app.apk",
                            installedAssetUrl = "https://example.invalid/1.apk",
                            latestVersion = if (i < 10) "2.0.0" else "1.0.0",
                            latestAssetName = "app.apk",
                            latestAssetUrl = "https://example.invalid/2.apk",
                            latestAssetSize = 100L,
                            appName = "App ${count - i}",
                            installSource = InstallSource.THIS_APP,
                            installedAt = 1L,
                            lastCheckedAt = 1L,
                            lastUpdatedAt = i.toLong(),
                            isUpdateAvailable = i < 10,
                            signingFingerprint = null,
                            systemArchitecture = "arm64-v8a",
                            fileExtension = "apk",
                        ),
                    updateState = UpdateState.Idle,
                )
            }.toImmutableList()
}
