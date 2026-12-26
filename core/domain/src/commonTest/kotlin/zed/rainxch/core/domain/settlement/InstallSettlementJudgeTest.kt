package zed.rainxch.core.domain.settlement

import zed.rainxch.core.domain.model.installation.DeviceChange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class InstallSettlementJudgeTest {
    private val oldHash = "sha256:${"a".repeat(64)}"
    private val newHash = "sha256:${"b".repeat(64)}"
    private val thirdHash = "sha256:${"c".repeat(64)}"

    private fun baseline(
        versionCode: Long = 23L,
        versionName: String? = "1.9.4",
        signingFingerprint: String? = "SIGN_A",
        boundAtMs: Long? = 1_000L,
        releaseId: Long? = 100L,
        assetId: Long? = 200L,
        installedDigest: String? = oldHash,
    ): InstalledBaseline =
        InstalledBaseline(
            installedTag = "testbuild-old",
            versionName = versionName,
            versionCode = versionCode,
            signingFingerprint = signingFingerprint,
            boundAtMs = boundAtMs,
            releaseId = releaseId,
            assetId = assetId,
            installedDigest = installedDigest,
        )

    private fun target(
        isPendingInstall: Boolean = true,
        releaseTag: String? = "testbuild-all-prs-20261226",
        releaseId: Long? = 100L,
        assetId: Long? = 201L,
        expectedDigest: String? = oldHash,
        sameTagSnapshotDigest: String? = oldHash,
        targetVersionCode: Long? = 23L,
        handoffStartedAtMs: Long? = null,
        hasParkedFile: Boolean = true,
    ): PendingTarget =
        PendingTarget(
            isPendingInstall = isPendingInstall,
            releaseTag = releaseTag,
            releaseId = releaseId,
            assetId = assetId,
            expectedDigest = expectedDigest,
            sameTagSnapshotDigest = sameTagSnapshotDigest,
            targetVersionCode = targetVersionCode,
            handoffStartedAtMs = handoffStartedAtMs,
            hasParkedFile = hasParkedFile,
        )

    private fun observation(
        versionCode: Long = 23L,
        versionName: String = "1.9.4",
        signingFingerprint: String? = "SIGN_A",
        lastUpdateTimeMs: Long? = 1_000L,
        isSplitApk: Boolean = false,
        byteProbe: SettlementByteProbe? = null,
    ): SystemObservation =
        SystemObservation(
            isInstalled = true,
            versionName = versionName,
            versionCode = versionCode,
            signingFingerprint = signingFingerprint,
            lastUpdateTimeMs = lastUpdateTimeMs,
            isSplitApk = isSplitApk,
            byteProbe = byteProbe,
        )

    @Test
    fun real_device_torn_self_update_row_heals_via_physical_parked_file_sha256_ignoring_stale_expected_digest() {
        val tornBaseline =
            baseline(
                versionCode = 23L,
                boundAtMs = 5_000L,
                releaseId = null,
                assetId = null,
                installedDigest = null,
            )
        val tornTarget =
            target(
                expectedDigest = oldHash,
                targetVersionCode = 23L,
                handoffStartedAtMs = null,
                hasParkedFile = true,
            )
        val phase1 =
            InstallSettlementJudge.evaluate(
                baseline = tornBaseline,
                target = tornTarget,
                observation = observation(versionCode = 23L, lastUpdateTimeMs = 5_000L),
                nowMs = 6_000L,
            )
        assertIs<InstallSettlementVerdict.NeedsByteProbe>(phase1)

        val phase2 =
            InstallSettlementJudge.evaluate(
                baseline = tornBaseline,
                target = tornTarget,
                observation =
                    observation(
                        versionCode = 23L,
                        lastUpdateTimeMs = 5_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = newHash,
                                parkedFileExists = true,
                                parkedFileSha256 = newHash,
                            ),
                    ),
                nowMs = 6_000L,
            )
        val landed = assertIs<InstallSettlementVerdict.Landed>(phase2)
        assertEquals("testbuild-all-prs-20261226", landed.resolvedTag)
        assertEquals(newHash, landed.provenDigest)
        assertEquals(5_000L, landed.settledAtMs)
    }

    @Test
    fun same_version_code_uninstalled_clobber_build_stays_waiting_and_is_not_short_circuited_by_parked_build_already_on_device() {
        val sameReleaseBaseline = baseline(versionCode = 23L, releaseId = 100L, assetId = 200L, installedDigest = oldHash)
        val clobberTarget =
            target(
                releaseId = 100L,
                assetId = 200L,
                expectedDigest = oldHash,
                targetVersionCode = 23L,
                handoffStartedAtMs = null,
                hasParkedFile = true,
            )
        val phase1 =
            InstallSettlementJudge.evaluate(
                baseline = sameReleaseBaseline,
                target = clobberTarget,
                observation = observation(versionCode = 23L, lastUpdateTimeMs = 1_000L),
                nowMs = 2_000L,
            )
        assertIs<InstallSettlementVerdict.NeedsByteProbe>(phase1)

        val phase2 =
            InstallSettlementJudge.evaluate(
                baseline = sameReleaseBaseline,
                target = clobberTarget,
                observation =
                    observation(
                        versionCode = 23L,
                        lastUpdateTimeMs = 1_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = oldHash,
                                parkedFileExists = true,
                                parkedFileSha256 = newHash,
                            ),
                    ),
                nowMs = 2_000L,
            )
        assertEquals(InstallSettlementVerdict.StillWaiting, phase2)
    }

    @Test
    fun same_version_code_external_reinstall_supersedes_and_preserves_observed_installed_digest() {
        val verdict =
            InstallSettlementJudge.evaluate(
                baseline = baseline(versionCode = 23L, boundAtMs = 1_000L, installedDigest = oldHash),
                target = target(expectedDigest = newHash, targetVersionCode = 23L, handoffStartedAtMs = null, hasParkedFile = true),
                observation =
                    observation(
                        versionCode = 23L,
                        lastUpdateTimeMs = 5_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = thirdHash,
                                parkedFileExists = true,
                                parkedFileSha256 = newHash,
                            ),
                    ),
                nowMs = 6_000L,
            )
        val superseded = assertIs<InstallSettlementVerdict.SupersededByExternal>(verdict)
        assertEquals(DeviceChange.NONE, superseded.change)
        assertEquals(thirdHash, superseded.observedInstalledDigest)
    }

    @Test
    fun store_signer_override_lands_when_parked_bytes_match_while_external_signer_hijack_supersedes() {
        val base = baseline(versionCode = 23L, signingFingerprint = "SIGN_OLD", boundAtMs = 1_000L)
        val tgt = target(expectedDigest = newHash, targetVersionCode = 24L, handoffStartedAtMs = 2_000L, hasParkedFile = true)

        val phase1 =
            InstallSettlementJudge.evaluate(
                baseline = base,
                target = tgt,
                observation = observation(versionCode = 24L, signingFingerprint = "SIGN_NEW", lastUpdateTimeMs = 3_000L),
                nowMs = 4_000L,
            )
        assertEquals(InstallSettlementVerdict.NeedsByteProbe(ProbeReason.SIGNER_CHANGED), phase1)

        val storeOverrideLanded =
            InstallSettlementJudge.evaluate(
                baseline = base,
                target = tgt,
                observation =
                    observation(
                        versionCode = 24L,
                        signingFingerprint = "SIGN_NEW",
                        lastUpdateTimeMs = 3_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = newHash,
                                parkedFileExists = true,
                                parkedFileSha256 = newHash,
                            ),
                    ),
                nowMs = 4_000L,
            )
        assertIs<InstallSettlementVerdict.Landed>(storeOverrideLanded)

        val externalHijack =
            InstallSettlementJudge.evaluate(
                baseline = base,
                target = tgt,
                observation =
                    observation(
                        versionCode = 24L,
                        signingFingerprint = "SIGN_NEW",
                        lastUpdateTimeMs = 3_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = thirdHash,
                                parkedFileExists = true,
                                parkedFileSha256 = newHash,
                            ),
                    ),
                nowMs = 4_000L,
            )
        val superseded = assertIs<InstallSettlementVerdict.SupersededByExternal>(externalHijack)
        assertEquals(DeviceChange.SIGNER_CHANGE, superseded.change)
        assertEquals(thirdHash, superseded.observedInstalledDigest)
    }

    @Test
    fun normal_version_code_increment_lands_in_phase_1_without_byte_probe_and_higher_external_code_supersedes() {
        val base = baseline(versionCode = 100L, boundAtMs = 1_000L)
        val tgt = target(releaseTag = "v2.0.0", expectedDigest = newHash, targetVersionCode = 200L, handoffStartedAtMs = 2_000L)

        val landed =
            InstallSettlementJudge.evaluate(
                baseline = base,
                target = tgt,
                observation = observation(versionCode = 200L, versionName = "2.0.0", lastUpdateTimeMs = 3_000L),
                nowMs = 4_000L,
            )
        val landedVerdict = assertIs<InstallSettlementVerdict.Landed>(landed)
        assertEquals("v2.0.0", landedVerdict.resolvedTag)
        assertEquals(newHash, landedVerdict.provenDigest)

        val ahead =
            InstallSettlementJudge.evaluate(
                baseline = base,
                target = tgt,
                observation = observation(versionCode = 300L, versionName = "3.0.0", lastUpdateTimeMs = 3_000L),
                nowMs = 4_000L,
            )
        val superseded = assertIs<InstallSettlementVerdict.SupersededByExternal>(ahead)
        assertEquals(DeviceChange.VERSION_CHANGE, superseded.change)
    }

    @Test
    fun rule_1_2_does_not_fallback_to_snapshot_hash_when_parked_file_exists_but_hash_failed() {
        val verdict =
            InstallSettlementJudge.evaluate(
                baseline = baseline(versionCode = 23L, boundAtMs = 1_000L, installedDigest = oldHash),
                target =
                    target(
                        expectedDigest = null,
                        sameTagSnapshotDigest = oldHash,
                        targetVersionCode = 23L,
                        handoffStartedAtMs = null,
                        hasParkedFile = true,
                    ),
                observation =
                    observation(
                        versionCode = 23L,
                        lastUpdateTimeMs = 1_000L,
                        byteProbe =
                            SettlementByteProbe(
                                installedApkSha256 = oldHash,
                                parkedFileExists = true,
                                parkedFileSha256 = null,
                            ),
                    ),
                nowMs = 2_000L,
            )
        assertEquals(InstallSettlementVerdict.StillWaiting, verdict)
    }

    @Test
    fun dead_park_missing_file_and_expired_handoff_return_abandoned() {
        val deadPark =
            InstallSettlementJudge.evaluate(
                baseline = baseline(versionCode = 100L),
                target =
                    target(
                        expectedDigest = null,
                        sameTagSnapshotDigest = null,
                        targetVersionCode = 200L,
                        handoffStartedAtMs = null,
                        hasParkedFile = false,
                    ),
                observation = observation(versionCode = 100L, lastUpdateTimeMs = 1_000L),
                nowMs = 2_000L,
            )
        assertEquals(InstallSettlementVerdict.Abandoned(AbandonReason.MISSING_PARKED_ARTIFACT), deadPark)

        val expired =
            InstallSettlementJudge.evaluate(
                baseline = baseline(versionCode = 100L),
                target = target(targetVersionCode = 200L, handoffStartedAtMs = 1_000L, hasParkedFile = true),
                observation = observation(versionCode = 100L, lastUpdateTimeMs = 1_000L),
                nowMs = 1_000L + DEFAULT_PENDING_INSTALL_TIMEOUT_MS + 1L,
            )
        assertEquals(InstallSettlementVerdict.Abandoned(AbandonReason.HANDOFF_EXPIRED), expired)
    }
}
