package zed.rainxch.tweaks.presentation

import androidx.compose.material.icons.Icons
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.presentation.components.overlays.KomiToastState
import zed.rainxch.core.presentation.icons.outlined.InstallMobile
import zed.rainxch.core.presentation.icons.outlined.Inventory2
import zed.rainxch.core.presentation.icons.outlined.Language
import zed.rainxch.core.presentation.icons.outlined.Translate
import zed.rainxch.core.presentation.icons.outlined.Wallpaper
import zed.rainxch.core.presentation.utils.ObserveAsEvents
import zed.rainxch.core.presentation.utils.formatFileSize
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.downloads_cleared
import zed.rainxch.githubstore.core.presentation.res.feedback_send_failed
import zed.rainxch.githubstore.core.presentation.res.feedback_send_success_email
import zed.rainxch.githubstore.core.presentation.res.feedback_send_success_github
import zed.rainxch.githubstore.core.presentation.res.language_restart_action
import zed.rainxch.githubstore.core.presentation.res.language_restart_required
import zed.rainxch.githubstore.core.presentation.res.proxy_saved
import zed.rainxch.githubstore.core.presentation.res.proxy_test_master_result
import zed.rainxch.githubstore.core.presentation.res.proxy_test_probe_failed
import zed.rainxch.githubstore.core.presentation.res.proxy_test_probe_ok
import zed.rainxch.githubstore.core.presentation.res.proxy_test_success
import zed.rainxch.githubstore.core.presentation.res.seen_history_cleared
import zed.rainxch.githubstore.core.presentation.res.select_language
import zed.rainxch.githubstore.core.presentation.res.translation_deepl_saved
import zed.rainxch.githubstore.core.presentation.res.translation_libre_saved
import zed.rainxch.githubstore.core.presentation.res.translation_microsoft_saved
import zed.rainxch.githubstore.core.presentation.res.translation_provider_saved
import zed.rainxch.githubstore.core.presentation.res.translation_youdao_saved
import zed.rainxch.githubstore.core.presentation.res.tweaks_diagnostics_share_error
import zed.rainxch.githubstore.core.presentation.res.tweaks_language_intro_body
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_connectivity
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_installs
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_look
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_storage
import zed.rainxch.githubstore.core.presentation.res.tweaks_section_translation
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_auto_check_off
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_auto_translate_on
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_diagnostics_size
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_direct
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_interval
import zed.rainxch.githubstore.core.presentation.res.tweaks_summary_storage_default
import zed.rainxch.githubstore.core.presentation.res.tweaks_translate_cache_clear_failed
import zed.rainxch.githubstore.core.presentation.res.tweaks_translate_cache_cleared
import zed.rainxch.tweaks.presentation.components.ClearDownloadsDialog
import zed.rainxch.tweaks.presentation.components.LanguagePickerSheet
import zed.rainxch.tweaks.presentation.components.desktop.DesktopSection
import zed.rainxch.tweaks.presentation.feedback.components.FeedbackBottomSheet
import zed.rainxch.tweaks.presentation.feedback.model.FeedbackChannel
import zed.rainxch.tweaks.presentation.res.tweaks_archive_destination_export_done
import zed.rainxch.tweaks.presentation.res.tweaks_archive_destination_export_failed
import zed.rainxch.tweaks.presentation.res.Res as TweaksRes

internal fun tweaksSectionIcon(section: DesktopSection): ImageVector =
    when (section) {
        DesktopSection.LOOK -> Icons.Outlined.Wallpaper
        DesktopSection.CONNECTIVITY -> Icons.Outlined.Language
        DesktopSection.INSTALLS -> Icons.Outlined.InstallMobile
        DesktopSection.TRANSLATION -> Icons.Outlined.Translate
        DesktopSection.STORAGE -> Icons.Outlined.Inventory2
    }

@Composable
internal fun tweaksSectionTitle(section: DesktopSection): String =
    when (section) {
        DesktopSection.LOOK -> stringResource(Res.string.tweaks_section_look)
        DesktopSection.CONNECTIVITY -> stringResource(Res.string.tweaks_section_connectivity)
        DesktopSection.INSTALLS -> stringResource(Res.string.tweaks_section_installs)
        DesktopSection.TRANSLATION -> stringResource(Res.string.tweaks_section_translation)
        DesktopSection.STORAGE -> stringResource(Res.string.tweaks_section_storage)
    }

internal fun tweaksSectionSearchTitle(section: DesktopSection): String =
    when (section) {
        DesktopSection.LOOK -> "Appearance & browsing 外观与浏览"
        DesktopSection.CONNECTIVITY -> "Network, mirrors & hosts 网络镜像源站"
        DesktopSection.INSTALLS -> "Installs & updates 安装与更新"
        DesktopSection.TRANSLATION -> "Translation & reading 翻译与内容辅助"
        DesktopSection.STORAGE -> "Storage, backup & diagnostics 存储备份诊断"
    }

internal fun tweaksSectionKeywords(section: DesktopSection): String =
    when (section) {
        DesktopSection.LOOK -> "theme accent motion font language grid refresh hidden clipboard 主题 配色 动画 字体 语言 网格 刷新率 已读 隐藏 剪贴板"
        DesktopSection.CONNECTIVITY -> "network proxy mirror forgejo token concurrency 代理 镜像 源站 令牌 并发 省流"
        DesktopSection.INSTALLS -> "install update shizuku dhizuku root prerelease skip interval 安装 更新 预发布 跳过 间隔 归属"
        DesktopSection.TRANSLATION -> "translate google deepl youdao microsoft libre auto cache 翻译 自动 卡片 缓存"
        DesktopSection.STORAGE -> "storage cache download directory backup export diagnostics log feedback 存储 缓存 下载 目录 备份 导出 诊断 日志 反馈"
    }

@Composable
internal fun tweaksSectionSummary(
    section: DesktopSection,
    state: TweaksState,
    currentLanguageLabel: String,
): String =
    when (section) {
        DesktopSection.LOOK -> {
            "$currentLanguageLabel · ${state.motionPreference.name}"
        }

        DesktopSection.CONNECTIVITY -> {
            state.activeMirrorSummary.ifBlank { stringResource(Res.string.tweaks_summary_direct) }
        }

        DesktopSection.INSTALLS -> {
            if (state.updateCheckEnabled) {
                stringResource(Res.string.tweaks_summary_interval, state.updateCheckIntervalHours)
            } else {
                stringResource(Res.string.tweaks_summary_auto_check_off)
            }
        }

        DesktopSection.TRANSLATION -> {
            if (state.autoTranslateEnabled) {
                stringResource(Res.string.tweaks_summary_auto_translate_on)
            } else {
                state.translationProvider.name
            }
        }

        DesktopSection.STORAGE -> {
            if (state.diagnosticUsedBytes > 0L) {
                stringResource(Res.string.tweaks_summary_diagnostics_size, formatFileSize(state.diagnosticUsedBytes))
            } else {
                state.cacheSize.ifBlank { stringResource(Res.string.tweaks_summary_storage_default) }
            }
        }
    }

internal fun filterTweaksSections(query: String): List<DesktopSection> {
    val trimmed = query.trim()
    if (trimmed.isBlank()) return emptyList()
    return DesktopSection.entries.filter { section ->
        tweaksSectionSearchTitle(section).contains(trimmed, ignoreCase = true) ||
            tweaksSectionKeywords(section).contains(trimmed, ignoreCase = true)
    }
}

@Suppress("CyclomaticComplexMethod", "LongMethod")
@Composable
internal fun ObserveTweaksEvents(
    viewModel: TweaksViewModel,
    toastState: KomiToastState,
    coroutineScope: CoroutineScope,
    onScrollToConnectivity: () -> Unit = {},
) {
    ObserveAsEvents(viewModel.events) { event ->
        when (event) {
            TweaksEvent.OnAppLanguageChangeRequiresRestart -> {
                coroutineScope.launch {
                    toastState.warning(
                        message = getString(Res.string.language_restart_required),
                        actionLabel = getString(Res.string.language_restart_action),
                        onAction = { restartAppAfterLanguageChange() },
                    )
                }
            }

            TweaksEvent.OnCacheCleared -> {
                coroutineScope.launch { toastState.info(getString(Res.string.downloads_cleared)) }
            }

            is TweaksEvent.OnCacheClearError -> {
                coroutineScope.launch { toastState.danger(event.message) }
            }

            TweaksEvent.OnProxySaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.proxy_saved)) }
            }

            is TweaksEvent.OnProxySaveError -> {
                coroutineScope.launch { toastState.danger(event.message) }
            }

            is TweaksEvent.OnProxyTestSuccess -> {
                coroutineScope.launch { toastState.success(getString(Res.string.proxy_test_success, event.latencyMs)) }
            }

            is TweaksEvent.OnProxyTestError -> {
                coroutineScope.launch { toastState.danger(event.message) }
            }

            is TweaksEvent.OnMasterProxyTestResult -> {
                coroutineScope.launch {
                    val latencies = listOf(event.searchMs, event.downloadMs, event.translationMs)
                    val parts =
                        latencies.map { ms ->
                            if (ms != null) getString(Res.string.proxy_test_probe_ok, ms) else getString(Res.string.proxy_test_probe_failed)
                        }
                    val message = getString(Res.string.proxy_test_master_result, parts[0], parts[1], parts[2])
                    when {
                        latencies.all { it != null } -> toastState.success(message)
                        latencies.all { it == null } -> toastState.danger(message)
                        else -> toastState.warning(message)
                    }
                }
            }

            TweaksEvent.OnSeenHistoryCleared -> {
                coroutineScope.launch { toastState.info(getString(Res.string.seen_history_cleared)) }
            }

            TweaksEvent.OnTranslationProviderSaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.translation_provider_saved)) }
            }

            TweaksEvent.OnYoudaoCredentialsSaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.translation_youdao_saved)) }
            }

            TweaksEvent.OnLibreTranslateCredentialsSaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.translation_libre_saved)) }
            }

            TweaksEvent.OnDeeplCredentialsSaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.translation_deepl_saved)) }
            }

            TweaksEvent.OnMicrosoftTranslatorCredentialsSaved -> {
                coroutineScope.launch { toastState.success(getString(Res.string.translation_microsoft_saved)) }
            }

            TweaksEvent.OnDiagnosticsShareFailed -> {
                coroutineScope.launch { toastState.danger(getString(Res.string.tweaks_diagnostics_share_error)) }
            }

            is TweaksEvent.OnArchiveExportFinished -> {
                coroutineScope.launch {
                    toastState.success(getString(TweaksRes.string.tweaks_archive_destination_export_done, event.count))
                }
            }

            TweaksEvent.OnArchiveExportFailed -> {
                coroutineScope.launch { toastState.danger(getString(TweaksRes.string.tweaks_archive_destination_export_failed)) }
            }

            TweaksEvent.OnScrollToConnectivity -> {
                viewModel.onAction(TweaksAction.OnDesktopSectionSelected(DesktopSection.CONNECTIVITY))
                viewModel.onAction(TweaksAction.OnMobileSectionSelected(DesktopSection.CONNECTIVITY))
                onScrollToConnectivity()
            }

            TweaksEvent.OnTranslationCacheCleared -> {
                coroutineScope.launch { toastState.success(getString(Res.string.tweaks_translate_cache_cleared)) }
            }

            TweaksEvent.OnTranslationCacheClearError -> {
                coroutineScope.launch { toastState.danger(getString(Res.string.tweaks_translate_cache_clear_failed)) }
            }
        }
    }
}

@Composable
internal fun TweaksDialogs(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    toastState: KomiToastState,
    coroutineScope: CoroutineScope,
) {
    if (state.isClearDownloadsDialogVisible) {
        ClearDownloadsDialog(
            cacheSize = state.cacheSize,
            onDismissRequest = { onAction(TweaksAction.OnClearDownloadsDismiss) },
            onConfirm = { onAction(TweaksAction.OnClearDownloadsConfirm) },
        )
    }

    if (state.isLanguageSheetVisible) {
        LanguagePickerSheet(
            title = stringResource(Res.string.select_language),
            options = state.languagePickerOptions,
            selectedId = state.selectedAppLanguage,
            query = state.languageQuery,
            onQueryChange = { onAction(TweaksAction.OnLanguageQueryChange(it)) },
            intro = stringResource(Res.string.tweaks_language_intro_body),
            onSelect = { onAction(TweaksAction.OnAppLanguageSelected(it)) },
            onDismiss = { onAction(TweaksAction.OnLanguagePickerDismiss) },
        )
    }

    if (state.isFeedbackSheetVisible) {
        FeedbackBottomSheet(
            onDismiss = { onAction(TweaksAction.OnFeedbackDismiss) },
            onSent = { channel ->
                onAction(TweaksAction.OnFeedbackDismiss)
                coroutineScope.launch {
                    val msg =
                        when (channel) {
                            FeedbackChannel.EMAIL -> getString(Res.string.feedback_send_success_email)
                            FeedbackChannel.GITHUB -> getString(Res.string.feedback_send_success_github)
                        }
                    toastState.success(msg)
                }
            },
            onError = {
                coroutineScope.launch {
                    toastState.danger(getString(Res.string.feedback_send_failed))
                }
            },
        )
    }
}
