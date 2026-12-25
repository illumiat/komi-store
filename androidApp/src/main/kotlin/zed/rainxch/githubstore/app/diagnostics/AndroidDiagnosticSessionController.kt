package zed.rainxch.githubstore.app.diagnostics

import android.os.Build
import zed.rainxch.core.domain.diagnostics.DiagnosticExportScope
import zed.rainxch.core.domain.diagnostics.DiagnosticRecorder
import zed.rainxch.core.domain.diagnostics.DiagnosticSessionController
import zed.rainxch.core.domain.system.AppVersionInfo
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

internal class AndroidDiagnosticSessionController(
    private val recorder: DiagnosticRecorder,
    private val appVersionInfo: AppVersionInfo,
) : DiagnosticSessionController {
    override suspend fun buildShareBundle(): String? {
        val export = recorder.prepareExport(DiagnosticExportScope.ALL_RETAINED)
        if (export.content.isBlank()) return null
        val verboseUntil = export.verboseCaptureUntilEpochMs?.let { Instant.fromEpochMilliseconds(it).toString() } ?: "none"
        return buildString {
            appendLine("Komi Store diagnostic bundle")
            appendLine("schemaVersion: ${export.schemaVersion}")
            appendLine("generated: ${OffsetDateTime.now().format(TIMESTAMP_FORMAT)}")
            appendLine("app: Komi Store ${appVersionInfo.versionName}")
            appendLine("package: zed.rainxch.githubstore")
            appendLine("device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("os: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("captureThreshold: ${export.captureThreshold.name}")
            appendLine("verboseCaptureUntil: $verboseUntil")
            appendLine("capacityMiB: ${export.capacity.displayMiB()}")
            appendLine("levelCounts: ${export.levelCounts}")
            appendLine("droppedEvents: ${export.droppedEvents}")
            appendLine("writeFailures: ${export.writeFailures}")
            appendLine()
            append(export.content)
        }
    }

    private companion object {
        val TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX")
    }
}
