package zed.rainxch.tweaks.presentation.components.sections

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.appearance.AccentId
import zed.rainxch.core.domain.model.appearance.AppPersonality
import zed.rainxch.core.presentation.icons.outlined.InstallMobile
import zed.rainxch.core.presentation.icons.outlined.Inventory2
import zed.rainxch.core.presentation.icons.outlined.Language
import zed.rainxch.core.presentation.icons.outlined.Translate
import zed.rainxch.core.presentation.icons.outlined.Wallpaper
import zed.rainxch.core.presentation.utils.formatFileSize
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.feedback_hub_subtitle
import zed.rainxch.githubstore.core.presentation.res.select_language
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_capture_default
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_capture_verbose
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_entry_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_summary_used
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_access_tokens
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_feedback
import zed.rainxch.githubstore.core.presentation.res.tweaks_entry_subtitle_tap
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_connectivity
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_installs
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_look
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_storage
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_translation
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
    if (showHead) {
        SettingsSectionHead(
            label = stringResource(Res.string.tweaks_section_look),
            slot = TweaksDecorSlot.LookAndFeel,
            icon = Icons.Outlined.Wallpaper,
        )
    }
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
    if (showHead) {
        SettingsSectionHead(
            label = stringResource(Res.string.tweaks_section_connectivity),
            slot = TweaksDecorSlot.Connectivity,
            icon = Icons.Outlined.Language,
        )
    }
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
    if (showHead) {
        SettingsSectionHead(
            label = stringResource(Res.string.tweaks_section_installs),
            slot = TweaksDecorSlot.InstallsUpdates,
            icon = Icons.Outlined.InstallMobile,
        )
    }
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
    if (showHead) {
        SettingsSectionHead(
            label = stringResource(Res.string.tweaks_section_translation),
            slot = TweaksDecorSlot.Connectivity,
            icon = Icons.Outlined.Translate,
        )
    }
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
    if (showHead) {
        SettingsSectionHead(
            label = stringResource(Res.string.tweaks_section_storage),
            slot = TweaksDecorSlot.Diagnostics,
            icon = Icons.Outlined.Inventory2,
        )
    }
    storageSectionContent(state = state, onAction = onAction)
    val captureLabel =
        if (state.diagnosticVerboseUntilEpochMs != null) {
            stringResource(Res.string.tweaks_diagnostics_capture_verbose)
        } else {
            stringResource(Res.string.tweaks_diagnostics_capture_default, state.diagnosticCaptureThreshold.name)
        }
    val usedSummary =
        if (state.diagnosticUsedBytes > 0L) {
            stringResource(Res.string.tweaks_diagnostics_summary_used, formatFileSize(state.diagnosticUsedBytes), captureLabel)
        } else {
            captureLabel
        }
    SettingsGroup {
        SettingsDrillRow(
            title = stringResource(Res.string.tweaks_diagnostics_entry_title),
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
