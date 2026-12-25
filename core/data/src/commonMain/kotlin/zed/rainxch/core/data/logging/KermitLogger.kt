package zed.rainxch.core.data.logging

import co.touchlab.kermit.Logger
import zed.rainxch.core.domain.diagnostics.DiagnosticLogRedactor
import zed.rainxch.core.domain.diagnostics.DiagnosticReporter
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.RuntimeDiagnosticEvent
import zed.rainxch.core.domain.logging.KomiStoreLogger
import java.util.concurrent.atomic.AtomicReference

object KermitLogger : KomiStoreLogger {
    private const val MAX_SUMMARY_CHARS = 240
    private val diagnosticReporter = AtomicReference<DiagnosticReporter?>(null)
    private val reportingInProgress = ThreadLocal.withInitial { false }

    fun bindDiagnosticReporter(reporter: DiagnosticReporter?) {
        diagnosticReporter.set(reporter)
    }

    override fun debug(message: String) {
        Logger.d(message)
    }

    override fun info(message: String) {
        Logger.i(message)
    }

    override fun warn(
        message: String,
        throwable: Throwable?,
    ) {
        Logger.w(message, throwable)
        bridgeDiagnostic(DiagnosticSeverity.WARN, stage = null, message = message, throwable = throwable)
    }

    override fun error(
        message: String,
        throwable: Throwable?,
    ) {
        Logger.e(message, throwable)
        bridgeDiagnostic(DiagnosticSeverity.ERROR, stage = null, message = message, throwable = throwable)
    }

    override fun withTag(tag: String): KomiStoreLogger = TaggedKermitLogger(tag, Logger.withTag(tag))

    @Suppress("TooGenericExceptionCaught")
    internal fun bridgeDiagnostic(
        severity: DiagnosticSeverity,
        stage: String?,
        message: String,
        throwable: Throwable?,
    ) {
        val reporter = diagnosticReporter.get() ?: return
        if (reportingInProgress.get() == true) return
        reportingInProgress.set(true)
        try {
            val reasonCode =
                throwable?.let { it::class.simpleName ?: "throwable" }
                    ?: if (severity == DiagnosticSeverity.ERROR) "loggerError" else "loggerWarn"
            val summary = sanitizeSummary(buildRawSummary(message, throwable))
            reporter.report(
                RuntimeDiagnosticEvent(
                    eventName = RuntimeDiagnosticEvent.EVENT_LOG,
                    outcome = if (severity == DiagnosticSeverity.ERROR) "error" else "warn",
                    severity = severity,
                    stage = stage,
                    reasonCode = reasonCode,
                    summary = summary,
                ),
            )
        } catch (_: Exception) {
            // Never fail or recurse back into logging from the diagnostic bridge.
        } finally {
            reportingInProgress.set(false)
        }
    }

    private fun buildRawSummary(
        message: String,
        throwable: Throwable?,
    ): String {
        val throwableMessage = throwable?.message?.takeIf { it.isNotBlank() }
        return when {
            throwableMessage == null -> message
            message.isBlank() -> throwableMessage
            else -> "$message: $throwableMessage"
        }
    }

    private fun sanitizeSummary(raw: String): String {
        val singleLine =
            DiagnosticLogRedactor
                .redact(raw)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
        return if (singleLine.length <= MAX_SUMMARY_CHARS) singleLine else singleLine.take(MAX_SUMMARY_CHARS)
    }
}

private class TaggedKermitLogger(
    private val tag: String,
    private val delegate: Logger,
) : KomiStoreLogger {
    override fun debug(message: String) {
        delegate.d(message)
    }

    override fun info(message: String) {
        delegate.i(message)
    }

    override fun warn(
        message: String,
        throwable: Throwable?,
    ) {
        delegate.w(message, throwable)
        KermitLogger.bridgeDiagnostic(DiagnosticSeverity.WARN, stage = tag, message = message, throwable = throwable)
    }

    override fun error(
        message: String,
        throwable: Throwable?,
    ) {
        delegate.e(message, throwable)
        KermitLogger.bridgeDiagnostic(DiagnosticSeverity.ERROR, stage = tag, message = message, throwable = throwable)
    }

    override fun withTag(tag: String): KomiStoreLogger = TaggedKermitLogger(tag, delegate.withTag(tag))
}
