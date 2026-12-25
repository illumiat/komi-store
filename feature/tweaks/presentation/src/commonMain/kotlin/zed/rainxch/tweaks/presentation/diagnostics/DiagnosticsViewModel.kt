package zed.rainxch.tweaks.presentation.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import zed.rainxch.core.domain.diagnostics.DiagnosticCapacity
import zed.rainxch.core.domain.diagnostics.DiagnosticExportScope
import zed.rainxch.core.domain.diagnostics.DiagnosticFilter
import zed.rainxch.core.domain.diagnostics.DiagnosticManagement
import zed.rainxch.core.domain.diagnostics.DiagnosticRecord
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.domain.diagnostics.DiagnosticStatus
import zed.rainxch.core.domain.helpers.ShareManager
import zed.rainxch.core.domain.repository.TweaksRepository
import kotlin.time.Clock

val DIAGNOSTIC_COMPONENTS: List<String> = listOf("update", "db", "runtime", "ui")

data class DiagnosticsState(
    val capacityDraft: String = DiagnosticCapacity.DEFAULT.displayMiB(),
    val capacityError: Boolean = false,
    val visibleLevels: Set<DiagnosticSeverity> = setOf(DiagnosticSeverity.WARN, DiagnosticSeverity.ERROR),
    val selectedComponent: String? = null,
    val operationIdFilter: String = "",
    val expandedRecordKey: String? = null,
    val records: List<DiagnosticRecord> = emptyList(),
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val status: DiagnosticStatus? = null,
    val showClearConfirm: Boolean = false,
    val shareError: Boolean = false,
    val verboseCaptureUntilEpochMs: Long? = null,
)

@Suppress("TooManyFunctions")
class DiagnosticsViewModel(
    private val management: DiagnosticManagement,
    private val shareManager: ShareManager,
    private val tweaksRepository: TweaksRepository,
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : ViewModel() {
    private val _state = MutableStateFlow(DiagnosticsState())
    val state: StateFlow<DiagnosticsState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            management.status.collect { status ->
                _state.update { current ->
                    current.copy(
                        status = status,
                        verboseCaptureUntilEpochMs = status.verboseCaptureUntilEpochMs ?: current.verboseCaptureUntilEpochMs,
                        capacityDraft = if (current.capacityDraft.isBlank()) status.capacity.displayMiB() else current.capacityDraft,
                    )
                }
            }
        }
        viewModelScope.launch {
            tweaksRepository.getDiagnosticVisibleLevels().collect { levels ->
                _state.update { it.copy(visibleLevels = levels) }
                refreshInternal()
            }
        }
        viewModelScope.launch {
            tweaksRepository.getDiagnosticCapacityMiB().collect { mebibytes ->
                val capacity = DiagnosticCapacity.fromMebibytes(mebibytes) ?: DiagnosticCapacity.DEFAULT
                management.setRetentionCapacity(capacity)
                _state.update { it.copy(capacityDraft = capacity.displayMiB()) }
            }
        }
        viewModelScope.launch {
            tweaksRepository.getDiagnosticVerboseUntilEpochMs().collect { storedUntil ->
                val activeUntil = storedUntil?.takeIf { it > clockEpochMs() }
                if (storedUntil != null && activeUntil == null) {
                    tweaksRepository.setDiagnosticVerboseUntilEpochMs(null)
                    management.setVerboseCaptureUntil(null)
                } else if (activeUntil != null) {
                    management.setVerboseCaptureUntil(activeUntil)
                }
                _state.update { it.copy(verboseCaptureUntilEpochMs = activeUntil) }
            }
        }
        refresh()
    }

    fun onCapacityChanged(text: String) {
        _state.update { it.copy(capacityDraft = text, capacityError = false) }
    }

    fun onCapacityCommit() {
        val capacity = DiagnosticCapacity.parse(_state.value.capacityDraft)
        if (capacity == null) {
            _state.update { it.copy(capacityError = true) }
            return
        }
        _state.update { it.copy(capacityError = false, capacityDraft = capacity.displayMiB()) }
        viewModelScope.launch {
            management.setRetentionCapacity(capacity)
            tweaksRepository.setDiagnosticCapacityMiB(capacity.mebibytes)
            refreshInternal()
        }
    }

    fun onToggleLevel(level: DiagnosticSeverity) {
        val updated =
            _state.value.visibleLevels.let { selected ->
                if (level in selected) selected - level else selected + level
            }
        _state.update { it.copy(visibleLevels = updated) }
        viewModelScope.launch { tweaksRepository.setDiagnosticVisibleLevels(updated) }
        refresh()
    }

    fun onSelectComponent(component: String?) {
        _state.update { it.copy(selectedComponent = component) }
        refresh()
    }

    fun onOperationIdFilterChanged(operationId: String) {
        _state.update { it.copy(operationIdFilter = operationId.trim()) }
        refresh()
    }

    fun onToggleRecordExpanded(key: String) {
        _state.update { current ->
            current.copy(expandedRecordKey = if (current.expandedRecordKey == key) null else key)
        }
    }

    fun onEnableVerboseCapture(durationMinutes: Int) {
        val untilEpochMs = clockEpochMs() + durationMinutes.toLong() * MILLIS_PER_MINUTE
        _state.update { it.copy(verboseCaptureUntilEpochMs = untilEpochMs) }
        viewModelScope.launch {
            tweaksRepository.setDiagnosticVerboseUntilEpochMs(untilEpochMs)
            management.setVerboseCaptureUntil(untilEpochMs)
        }
    }

    fun onDisableVerboseCapture() {
        _state.update { it.copy(verboseCaptureUntilEpochMs = null) }
        viewModelScope.launch {
            tweaksRepository.setDiagnosticVerboseUntilEpochMs(null)
            management.setVerboseCaptureUntil(null)
        }
    }

    fun onCopyRecord(record: DiagnosticRecord) {
        val details =
            buildString {
                appendLine(
                    "[${record.level.name}] ${record.timestamp.orEmpty()} ${record.component.orEmpty()} ${record.eventName.orEmpty()}",
                )
                if (!record.operationId.isNullOrBlank()) appendLine("operationId: ${record.operationId}")
                if (!record.outcome.isNullOrBlank()) appendLine("outcome: ${record.outcome}")
                if (!record.reasonCode.isNullOrBlank()) appendLine("reasonCode: ${record.reasonCode}")
                appendLine(record.line)
                record.data.forEach { (k, v) -> appendLine("$k: $v") }
            }.trimEnd()
        shareManager.shareText(details)
    }

    fun onLoadMore() {
        val current = _state.value
        if (!current.hasMore || current.nextCursor == null || current.isLoading) return
        viewModelScope.launch { loadPage(cursor = current.nextCursor, append = true) }
    }

    fun onRequestClear() {
        _state.update { it.copy(showClearConfirm = true) }
    }

    fun onDismissClear() {
        _state.update { it.copy(showClearConfirm = false) }
    }

    fun onConfirmClear() {
        viewModelScope.launch {
            management.clearHistory()
            _state.update {
                it.copy(
                    showClearConfirm = false,
                    records = emptyList(),
                    nextCursor = null,
                    hasMore = false,
                    expandedRecordKey = null,
                )
            }
            refreshInternal()
        }
    }

    fun onExport(scope: DiagnosticExportScope) {
        viewModelScope.launch {
            try {
                val export = management.prepareExport(scope, currentFilter())
                if (export.content.isBlank()) {
                    _state.update { it.copy(shareError = true) }
                    return@launch
                }
                shareManager.shareFile(
                    fileName = "komi-store-diagnostics.txt",
                    content = export.content,
                    mimeType = "text/plain",
                )
                _state.update { it.copy(shareError = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(shareError = true) }
            }
        }
    }

    private fun refresh() {
        viewModelScope.launch { refreshInternal() }
    }

    private suspend fun refreshInternal() {
        loadPage(cursor = null, append = false)
    }

    private suspend fun loadPage(
        cursor: String?,
        append: Boolean,
    ) {
        _state.update { it.copy(isLoading = true) }
        try {
            val page = management.query(currentFilter(), cursor = cursor, limit = DiagnosticManagement.DEFAULT_PAGE_SIZE)
            _state.update { current ->
                current.copy(
                    records = if (append) current.records + page.records else page.records,
                    nextCursor = page.nextCursor,
                    hasMore = page.hasMore,
                    isLoading = false,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            _state.update { it.copy(isLoading = false) }
        }
    }

    private fun currentFilter(): DiagnosticFilter {
        val current = _state.value
        return DiagnosticFilter(
            levels = current.visibleLevels,
            component = current.selectedComponent?.takeIf { it.isNotBlank() },
            operationId = current.operationIdFilter.takeIf { it.isNotBlank() },
        )
    }

    private companion object {
        const val MILLIS_PER_MINUTE = 60_000L
    }
}
