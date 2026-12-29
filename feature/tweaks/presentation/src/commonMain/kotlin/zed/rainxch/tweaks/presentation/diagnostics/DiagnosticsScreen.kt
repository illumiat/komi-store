package zed.rainxch.tweaks.presentation.diagnostics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import zed.rainxch.core.domain.diagnostics.DiagnosticExportScope
import zed.rainxch.core.domain.diagnostics.DiagnosticRecord
import zed.rainxch.core.domain.diagnostics.DiagnosticSeverity
import zed.rainxch.core.presentation.components.bars.KomiTopBar
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButton
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.chips.KomiChip
import zed.rainxch.core.presentation.components.feedback.KomiInPlaceConfirmIconButton
import zed.rainxch.core.presentation.components.inputs.KomiTextField
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.rememberKomiToastState
import zed.rainxch.core.presentation.components.scaffold.KomiScaffold
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.ContentCopy
import zed.rainxch.core.presentation.icons.outlined.DeleteOutline
import zed.rainxch.core.presentation.layout.withoutBottom
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalStatusColors
import zed.rainxch.core.presentation.utils.formatFileSize
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_cancel
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_capacity_error
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_capacity_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_clear_confirm
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_clear_confirm_action
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_empty_filtered
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_empty_hidden
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_export_all
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_export_current
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_share_error
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_storage_title
import kotlin.time.Clock

private val DIAGNOSTICS_STAGE_MAX_WIDTH = 840.dp
private const val VERBOSE_FIFTEEN_MIN = 15
private const val VERBOSE_SIXTY_MIN = 60
private const val COUNTDOWN_TICK_MS = 1_000L
private const val SECONDS_PER_MINUTE = 60L

@Composable
fun DiagnosticsRoot(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: DiagnosticsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val toastState = rememberKomiToastState()

    val verboseUntil = state.verboseCaptureUntilEpochMs
    var remainingSeconds by remember(verboseUntil) {
        mutableLongStateOf(computeRemainingSeconds(verboseUntil))
    }

    // Countdown only ticks while this screen is visible and a temporary verbose window is active.
    LaunchedEffect(verboseUntil) {
        if (verboseUntil == null) {
            remainingSeconds = 0L
            return@LaunchedEffect
        }
        while (true) {
            val left = computeRemainingSeconds(verboseUntil)
            remainingSeconds = left
            if (left <= 0L) {
                viewModel.onDisableVerboseCapture()
                break
            }
            delay(COUNTDOWN_TICK_MS)
        }
    }

    KomiScaffold(
        modifier = modifier,
        topBar = {
            KomiTopBar(
                title = "运行诊断与网络日志",
                onBack = onNavigateBack,
                actions = {
                    KomiIconButton(
                        icon = Icons.Outlined.Share,
                        contentDescription = stringResource(Res.string.tweaks_diagnostics_export_current),
                        onClick = { viewModel.onExport(DiagnosticExportScope.CURRENT_RESULTS) },
                        size = KomiIconButtonSize.Sm,
                    )
                    KomiIconButton(
                        icon = Icons.Outlined.DeleteOutline,
                        contentDescription = "清空日志",
                        onClick = viewModel::onRequestClear,
                        size = KomiIconButtonSize.Sm,
                        variant = KomiButtonVariant.Destructive,
                    )
                },
            )
        },
        toastState = toastState,
    ) { innerPadding ->
        val bottomInset = innerPadding.calculateBottomPadding()
        Box(modifier = Modifier.fillMaxSize().padding(innerPadding.withoutBottom())) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = 12.dp + bottomInset,
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "control") {
                    KomiStageRail(maxWidth = DIAGNOSTICS_STAGE_MAX_WIDTH) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CaptureControlCard(
                                state = state,
                                remainingSeconds = remainingSeconds,
                                onEnableVerbose = viewModel::onEnableVerboseCapture,
                                onDisableVerbose = viewModel::onDisableVerboseCapture,
                                onCapacityChange = viewModel::onCapacityChanged,
                                onCapacityCommit = viewModel::onCapacityCommit,
                                onExport = viewModel::onExport,
                                onConfirmClear = viewModel::onConfirmClear,
                                onDismissClear = viewModel::onDismissClear,
                            )
                            FilterBar(
                                state = state,
                                onToggleLevel = viewModel::onToggleLevel,
                                onSelectComponent = viewModel::onSelectComponent,
                                onOperationIdChange = viewModel::onOperationIdFilterChanged,
                            )
                        }
                    }
                }

                when {
                    state.visibleLevels.isEmpty() -> {
                        item(key = "empty_hidden") {
                            KomiStageRail(maxWidth = DIAGNOSTICS_STAGE_MAX_WIDTH) {
                                KomiText(
                                    text = stringResource(Res.string.tweaks_diagnostics_empty_hidden),
                                    role = KomiTextRole.Body,
                                    color = LocalPersonality.current.colors.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                    }

                    state.records.isEmpty() && !state.isLoading -> {
                        item(key = "empty_filtered") {
                            KomiStageRail(maxWidth = DIAGNOSTICS_STAGE_MAX_WIDTH) {
                                KomiText(
                                    text = stringResource(Res.string.tweaks_diagnostics_empty_filtered),
                                    role = KomiTextRole.Body,
                                    color = LocalPersonality.current.colors.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 24.dp),
                                )
                            }
                        }
                    }

                    else -> {
                        items(
                            items = state.records,
                            key = { "${it.level}:${it.recordOrder}" },
                        ) { record ->
                            val recordKey = "${record.level}:${record.recordOrder}"
                            KomiStageRail(maxWidth = DIAGNOSTICS_STAGE_MAX_WIDTH) {
                                DiagnosticRecordCard(
                                    record = record,
                                    expanded = state.expandedRecordKey == recordKey,
                                    onToggleExpand = { viewModel.onToggleRecordExpanded(recordKey) },
                                    onFilterByOperationId = { opId -> viewModel.onOperationIdFilterChanged(opId) },
                                    onCopy = { viewModel.onCopyRecord(record) },
                                )
                            }
                        }
                        if (state.hasMore) {
                            item(key = "load_more") {
                                KomiStageRail(maxWidth = DIAGNOSTICS_STAGE_MAX_WIDTH) {
                                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        KomiButton(
                                            onClick = viewModel::onLoadMore,
                                            label = "加载更多日志",
                                            variant = KomiButtonVariant.Tonal,
                                            size = KomiButtonSize.Sm,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item(key = "bottom_spacer") {
                    Spacer(Modifier.height(24.dp))
                }
            }
        }
    }
}

private fun computeRemainingSeconds(untilEpochMs: Long?): Long {
    if (untilEpochMs == null) return 0L
    val diffMs = untilEpochMs - Clock.System.now().toEpochMilliseconds()
    return (diffMs / COUNTDOWN_TICK_MS).coerceAtLeast(0L)
}

private fun formatCountdown(seconds: Long): String {
    val mins = seconds / SECONDS_PER_MINUTE
    val secs = seconds % SECONDS_PER_MINUTE
    return "${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}"
}

@Composable
private fun CaptureControlCard(
    state: DiagnosticsState,
    remainingSeconds: Long,
    onEnableVerbose: (Int) -> Unit,
    onDisableVerbose: () -> Unit,
    onCapacityChange: (String) -> Unit,
    onCapacityCommit: () -> Unit,
    onExport: (DiagnosticExportScope) -> Unit,
    onConfirmClear: () -> Unit,
    onDismissClear: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val status = state.status
    val totalDropped = status?.levels?.values?.sumOf { it.droppedEvents } ?: 0L
    val totalFailures = status?.levels?.values?.sumOf { it.writeFailures } ?: 0L
    val isVerboseActive = state.verboseCaptureUntilEpochMs != null && remainingSeconds > 0L

    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    KomiText(
                        text =
                            if (isVerboseActive) {
                                "临时详细采集已开启 (INFO + DEBUG)"
                            } else {
                                "默认持久化门槛：WARN + ERROR"
                            },
                        role = KomiTextRole.CardTitle,
                        color = if (isVerboseActive) colors.primary else colors.onSurface,
                    )
                    KomiText(
                        text =
                            if (isVerboseActive) {
                                "剩余时间 ${formatCountdown(remainingSeconds)}，到期自动恢复默认门槛"
                            } else {
                                "日常运行零 DEBUG 落盘开销，排查问题时可临时开启"
                            },
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                KomiChip(
                    label = "15 分钟",
                    selected = false,
                    onClick = { onEnableVerbose(VERBOSE_FIFTEEN_MIN) },
                )
                KomiChip(
                    label = "1 小时",
                    selected = false,
                    onClick = { onEnableVerbose(VERBOSE_SIXTY_MIN) },
                )
                if (isVerboseActive) {
                    KomiChip(
                        label = "立即关闭",
                        selected = true,
                        onClick = onDisableVerbose,
                    )
                }
            }
            var wasFocused by remember { mutableStateOf(false) }
            KomiTextField(
                value = state.capacityDraft,
                onValueChange = onCapacityChange,
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            if (wasFocused && !focusState.isFocused) {
                                keyboardController?.hide()
                                onCapacityCommit()
                            }
                            wasFocused = focusState.isFocused
                        },
                label = stringResource(Res.string.tweaks_diagnostics_capacity_title),
                error = if (state.capacityError) stringResource(Res.string.tweaks_diagnostics_capacity_error) else null,
                keyboardType = KeyboardType.Number,
                onCommit = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                },
                trailing = {
                    KomiText(text = "MiB", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
                },
            )
            if (status != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    KomiText(
                        text = stringResource(Res.string.tweaks_diagnostics_storage_title),
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                    KomiText(
                        text =
                            "${formatFileSize(status.usedBytes)} / ${formatFileSize(status.capacity.bytes)}" +
                                " · 丢弃 $totalDropped · 失败 $totalFailures",
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            if (state.shareError) {
                KomiText(
                    text = stringResource(Res.string.tweaks_diagnostics_share_error),
                    role = KomiTextRole.Caption,
                    color = colors.error,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                KomiButton(
                    onClick = { onExport(DiagnosticExportScope.CURRENT_RESULTS) },
                    label = stringResource(Res.string.tweaks_diagnostics_export_current),
                    variant = KomiButtonVariant.Tonal,
                    size = KomiButtonSize.Sm,
                )
                KomiButton(
                    onClick = { onExport(DiagnosticExportScope.ALL_RETAINED) },
                    label = stringResource(Res.string.tweaks_diagnostics_export_all),
                    variant = KomiButtonVariant.Outline,
                    size = KomiButtonSize.Sm,
                )
            }
            if (state.showClearConfirm) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KomiText(
                        text = stringResource(Res.string.tweaks_diagnostics_clear_confirm),
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KomiButton(
                            onClick = onConfirmClear,
                            label = stringResource(Res.string.tweaks_diagnostics_clear_confirm_action),
                            variant = KomiButtonVariant.Destructive,
                            size = KomiButtonSize.Sm,
                        )
                        KomiButton(
                            onClick = onDismissClear,
                            label = stringResource(Res.string.tweaks_diagnostics_cancel),
                            variant = KomiButtonVariant.Tonal,
                            size = KomiButtonSize.Sm,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterBar(
    state: DiagnosticsState,
    onToggleLevel: (DiagnosticSeverity) -> Unit,
    onSelectComponent: (String?) -> Unit,
    onOperationIdChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DiagnosticSeverity.entries.forEach { level ->
                KomiChip(
                    label = level.name,
                    selected = level in state.visibleLevels,
                    onClick = { onToggleLevel(level) },
                )
            }
        }
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KomiChip(
                label = "全部组件",
                selected = state.selectedComponent == null,
                onClick = { onSelectComponent(null) },
            )
            DIAGNOSTIC_COMPONENTS.forEach { component ->
                KomiChip(
                    label = component,
                    selected = state.selectedComponent == component,
                    onClick = {
                        onSelectComponent(if (state.selectedComponent == component) null else component)
                    },
                )
            }
        }
        KomiTextField(
            value = state.operationIdFilter,
            onValueChange = onOperationIdChange,
            modifier = Modifier.fillMaxWidth(),
            label = "按 operationId 追踪因果链",
            placeholder = "点击下方任意日志胶囊自动填入",
            trailing =
                if (state.operationIdFilter.isNotBlank()) {
                    {
                        KomiIconButton(
                            icon = Icons.Outlined.Close,
                            contentDescription = "清除追踪过滤",
                            onClick = { onOperationIdChange("") },
                            size = KomiIconButtonSize.Sm,
                        )
                    }
                } else {
                    null
                },
        )
    }
}

@Composable
private fun DiagnosticRecordCard(
    record: DiagnosticRecord,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onFilterByOperationId: (String) -> Unit,
    onCopy: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val statusColors = LocalStatusColors.current
    val levelColor =
        when (record.level) {
            DiagnosticSeverity.ERROR -> statusColors.statusError
            DiagnosticSeverity.WARN -> statusColors.statusWarning
            DiagnosticSeverity.INFO -> colors.primary
            DiagnosticSeverity.DEBUG -> colors.onSurfaceVariant
        }
    val shape = RoundedCornerShape(LocalPersonality.current.shape.cornerSmall)

    KomiSurface(
        modifier = Modifier.fillMaxWidth().clip(shape).clickable(onClick = onToggleExpand),
        elevation = KomiSurfaceElevation.Card,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier =
                            Modifier
                                .clip(shape)
                                .background(colors.surfaceContainerHigh)
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        KomiText(
                            text = record.level.name,
                            role = KomiTextRole.LabelSmall,
                            color = levelColor,
                        )
                    }
                    KomiText(
                        text = listOfNotNull(record.component, record.eventName).joinToString(" · ").ifBlank { "event" },
                        role = KomiTextRole.Label,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                record.timestamp?.let { ts ->
                    KomiText(
                        text = ts,
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            val meta = listOfNotNull(record.outcome, record.reasonCode).joinToString(" / ")
            if (meta.isNotBlank()) {
                KomiText(
                    text = meta,
                    role = KomiTextRole.Caption,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            KomiText(
                text = AnnotatedString(record.line, spanStyle = SpanStyle(fontFamily = FontFamily.Monospace)),
                role = KomiTextRole.Caption,
                color = colors.onSurface,
                maxLines = if (expanded) 16 else 3,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                record.operationId?.takeIf { it.isNotBlank() }?.let { opId ->
                    KomiChip(
                        label = "op: $opId",
                        selected = false,
                        onClick = { onFilterByOperationId(opId) },
                    )
                } ?: Spacer(Modifier.size(1.dp))
                KomiInPlaceConfirmIconButton(
                    onAction = onCopy,
                    contentDescription = "复制日志条目",
                    idleIcon = Icons.Filled.ContentCopy,
                )
            }
            if (expanded && record.data.isNotEmpty()) {
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(shape)
                            .background(colors.surfaceContainerHigh)
                            .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    record.data.forEach { (key, value) ->
                        KomiText(
                            text = AnnotatedString("$key = $value", spanStyle = SpanStyle(fontFamily = FontFamily.Monospace)),
                            role = KomiTextRole.Caption,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
