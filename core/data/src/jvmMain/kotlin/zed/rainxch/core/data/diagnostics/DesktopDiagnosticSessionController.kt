package zed.rainxch.core.data.diagnostics

import zed.rainxch.core.domain.diagnostics.DiagnosticExportScope
import zed.rainxch.core.domain.diagnostics.DiagnosticRecorder
import zed.rainxch.core.domain.diagnostics.DiagnosticSessionController
import zed.rainxch.core.domain.system.AppVersionInfo
import zed.rainxch.core.domain.system.DesktopOs
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Instant

class DesktopDiagnosticSessionController(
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
            appendLine("platform: Desktop ${DesktopOs.rawName} ${DesktopOs.version}")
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
