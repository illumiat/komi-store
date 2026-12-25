package zed.rainxch.tweaks.presentation.components.sections

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.appearance.AccentId
import zed.rainxch.core.domain.model.appearance.AppPersonality
import zed.rainxch.core.presentation.utils.formatFileSize
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.feedback_hub_subtitle
import zed.rainxch.githubstore.core.presentation.res.select_language
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_access_tokens
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_feedback
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_subtitle_tap
import zed.rainxch.tweaks.presentation.TweaksAction
import zed.rainxch.tweaks.presentation.TweaksState
import zed.rainxch.tweaks.presentation.components.appearance.AppearanceHeadline
import zed.rainxch.tweaks.presentation.components.shell.SettingsDrillRow
import zed.rainxch.tweaks.presentation.components.shell.SettingsGroup
import zed.rainxch.tweaks.presentation.components.shell.SettingsRow
import zed.rainxch.tweaks.presentation.components.shell.SettingsSectionHead
import zed.rainxch.tweaks.presentation.components.shell.SettingsValuePill
import zed.rainxch.tweaks.presentation.components.shell.TweaksDecorSlot

@Composable
fun ColumnScope.lookAndFeelSection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    personality: AppPersonality,
    accent: AccentId,
    onPersonalitySelected: (AppPersonality) -> Unit,
    onAccentSelected: (AccentId) -> Unit,
    currentLanguageLabel: String,
    onOpenLanguage: () -> Unit,
    onNavigateToHiddenRepositories: () -> Unit = {},
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("外观与浏览", TweaksDecorSlot.LookAndFeel)
    AppearanceHeadline(
        personality = personality,
        accent = accent,
        onPersonalitySelected = onPersonalitySelected,
        onAccentSelected = onAccentSelected,
    )
    appearanceSectionContent(state = state, onAction = onAction)
    SettingsGroup {
        SettingsRow(
            title = stringResource(Res.string.select_language),
            subtitle = currentLanguageLabel,
            last = true,
            onClick = onOpenLanguage,
            trailing = { SettingsValuePill(value = currentLanguageLabel, onClick = onOpenLanguage) },
        )
    }
    privacySectionContent(
        state = state,
        onAction = onAction,
        onNavigateToHiddenRepositories = onNavigateToHiddenRepositories,
    )
}

@Composable
fun ColumnScope.connectivitySection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    onNavigateToMirrorPicker: () -> Unit,
    onNavigateToHostTokens: () -> Unit = {},
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("网络、镜像与源站", TweaksDecorSlot.Connectivity)
    SourcesSectionContent(
        state = state,
        onAction = onAction,
        onNavigateToMirrorPicker = onNavigateToMirrorPicker,
    )
    SettingsGroup {
        SettingsDrillRow(
            title = stringResource(Res.string.tweaks_entry_access_tokens),
            subtitle = stringResource(Res.string.tweaks_entry_subtitle_tap),
            onClick = onNavigateToHostTokens,
            last = true,
        )
    }
    connectionSectionContent(state = state, onAction = onAction)
}

@Composable
fun ColumnScope.installsSection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    onNavigateToSkippedUpdates: () -> Unit,
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("安装与更新", TweaksDecorSlot.InstallsUpdates)
    installSectionContent(state = state, onAction = onAction)
    updatesSectionContent(
        state = state,
        onAction = onAction,
        onNavigateToSkippedUpdates = onNavigateToSkippedUpdates,
    )
}

@Composable
fun ColumnScope.translationSection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("翻译与内容辅助", TweaksDecorSlot.Connectivity)
    translationSectionContent(state = state, onAction = onAction)
}

@Composable
fun ColumnScope.storageAndDiagnosticsSection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    onNavigateToDiagnostics: () -> Unit,
    onOpenFeedback: () -> Unit,
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("存储、备份与诊断", TweaksDecorSlot.Diagnostics)
    storageSectionContent(state = state, onAction = onAction)
    val captureLabel =
        if (state.diagnosticVerboseUntilEpochMs != null) {
            "临时详细采集 (INFO + DEBUG)"
        } else {
            "默认门槛 (${state.diagnosticCaptureThreshold.name}+)"
        }
    val usedSummary =
        if (state.diagnosticUsedBytes > 0L) {
            "${formatFileSize(state.diagnosticUsedBytes)} · $captureLabel"
        } else {
            captureLabel
        }
    SettingsGroup {
        SettingsDrillRow(
            title = "运行诊断与网络日志",
            subtitle = usedSummary,
            onClick = onNavigateToDiagnostics,
        )
        SettingsDrillRow(
            title = stringResource(Res.string.tweaks_entry_feedback),
            subtitle = stringResource(Res.string.feedback_hub_subtitle),
            onClick = onOpenFeedback,
            last = true,
        )
    }
}

@Composable
fun ColumnScope.privacySection(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    onNavigateToHiddenRepositories: () -> Unit,
    onNavigateToHostTokens: () -> Unit,
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("隐私与数据", TweaksDecorSlot.PrivacyData)
    storageSectionContent(state = state, onAction = onAction)
    privacySectionContent(
        state = state,
        onAction = onAction,
        onNavigateToHiddenRepositories = onNavigateToHiddenRepositories,
    )
    SettingsGroup {
        SettingsDrillRow(
            title = stringResource(Res.string.tweaks_entry_access_tokens),
            subtitle = stringResource(Res.string.tweaks_entry_subtitle_tap),
            onClick = onNavigateToHostTokens,
            last = true,
        )
    }
}

@Composable
fun ColumnScope.appSection(
    onOpenFeedback: () -> Unit,
    showHead: Boolean = true,
) {
    if (showHead) SettingsSectionHead("应用与反馈", TweaksDecorSlot.App)
    SettingsGroup {
        SettingsDrillRow(
            title = stringResource(Res.string.tweaks_entry_feedback),
            subtitle = stringResource(Res.string.feedback_hub_subtitle),
            onClick = onOpenFeedback,
            last = true,
        )
    }
}
