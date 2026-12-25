package zed.rainxch.core.data.diagnostics

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import zed.rainxch.core.domain.diagnostics.DiagnosticCapacity
import zed.rainxch.core.domain.diagnostics.DiagnosticLogRedactor
import zed.rainxch.core.domain.diagnostics.DiagnosticManagement
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.RuntimeDiagnosticEvent
import zed.rainxch.core.domain.repository.TweaksRepository
import kotlin.time.Clock

private const val MAX_CRASH_SUMMARY_CHARS = 240
private const val APP_PACKAGE_PREFIX = "zed.rainxch."
private val CRASH_HEADER_PREFIXES =
    listOf(
        "Komi Store crash report",
        "time:",
        "thread:",
        "package:",
        "android:",
        "device:",
    )

data class UncaughtCrashSummary(
    val fileName: String,
    val exceptionClass: String,
    val appFrame: String?,
    val summary: String,
)

internal fun parseUncaughtCrashSummary(
    fileName: String,
    reportText: String,
): UncaughtCrashSummary {
    val lines = reportText.lineSequence().map { it.trim() }.toList()
    val exceptionLine =
        lines.firstOrNull { line ->
            line.isNotEmpty() &&
                !line.startsWith("at ") &&
                CRASH_HEADER_PREFIXES.none { prefix -> line.startsWith(prefix) }
        }
    val rawExceptionClass =
        exceptionLine
            ?.substringBefore(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: "UnknownException"
    val exceptionClass =
        DiagnosticLogRedactor
            .redact(rawExceptionClass)
            .replace('\r', ' ')
            .replace('\n', ' ')
            .trim()
    val appFrame =
        lines
            .firstOrNull { it.startsWith("at $APP_PACKAGE_PREFIX") }
            ?.removePrefix("at ")
            ?.trim()
            ?.let(DiagnosticLogRedactor::redact)
            ?.takeIf { it.isNotEmpty() }
    val rawSummary = if (appFrame != null) "$exceptionClass at $appFrame" else exceptionClass
    val summary =
        if (rawSummary.length <= MAX_CRASH_SUMMARY_CHARS) {
            rawSummary
        } else {
            rawSummary.take(MAX_CRASH_SUMMARY_CHARS)
        }
    return UncaughtCrashSummary(
        fileName = fileName,
        exceptionClass = exceptionClass,
        appFrame = appFrame,
        summary = summary,
    )
}

@Suppress("TooGenericExceptionCaught")
internal suspend fun restoreDiagnosticSession(
    management: DiagnosticManagement,
    tweaks: TweaksRepository,
    nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    try {
        val capacity =
            DiagnosticCapacity.fromMebibytes(tweaks.getDiagnosticCapacityMiB().first())
                ?: DiagnosticCapacity.DEFAULT
        management.setRetentionCapacity(capacity)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Keep default retention capacity when preferences cannot be read at startup.
    }

    try {
        val storedUntil = tweaks.getDiagnosticVerboseUntilEpochMs().first()
        val activeUntil = storedUntil?.takeIf { it > nowMs() }
        management.setVerboseCaptureUntil(activeUntil)
        if (storedUntil != null && activeUntil == null) {
            tweaks.setDiagnosticVerboseUntilEpochMs(null)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Keep default WARN capture threshold when preferences cannot be read at startup.
    }
}

@Suppress("TooGenericExceptionCaught")
internal suspend fun reportUncaughtCrashIfNew(
    latestCrash: () -> Pair<String, String>?,
    reporter: DiagnosticReporter,
    tweaks: TweaksRepository,
) {
    try {
        val (fileName, reportText) = latestCrash() ?: return
        val lastReported = tweaks.getLastReportedCrashFile().first()
        if (lastReported == fileName) return
        val parsed = parseUncaughtCrashSummary(fileName, reportText)
        val reasonCode = parsed.exceptionClass.substringAfterLast('.').ifBlank { "uncaughtCrash" }
        reporter.report(
            RuntimeDiagnosticEvent(
                eventName = RuntimeDiagnosticEvent.EVENT_UNCAUGHT_CRASH,
                outcome = "crashed",
                severity = DiagnosticSeverity.ERROR,
                stage = "uncaught-crash",
                reasonCode = reasonCode,
                summary = parsed.summary,
                extraData =
                    buildMap {
                        put("crashFile", parsed.fileName)
                        put("exceptionClass", parsed.exceptionClass)
                        parsed.appFrame?.let { put("appFrame", it) }
                    },
            ),
        )
        tweaks.setLastReportedCrashFile(fileName)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Crash reporting must never interrupt app startup.
    }
}
