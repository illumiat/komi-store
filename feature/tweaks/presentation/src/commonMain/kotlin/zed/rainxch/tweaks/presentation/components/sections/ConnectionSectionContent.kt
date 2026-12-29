package zed.rainxch.tweaks.presentation.components.sections

import androidx.compose.foundation.layout.Arrangement
import zed.rainxch.core.presentation.components.containers.KomiPresenceMode
import zed.rainxch.core.presentation.components.containers.KomiPresenceSlot
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import org.jetbrains.compose.resources.stringResource
import zed.rainxch.core.domain.model.settings.ProxyScope
import zed.rainxch.core.domain.repository.MAX_CONCURRENT_REQUESTS
import zed.rainxch.core.domain.repository.MIN_CONCURRENT_REQUESTS
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.inputs.KomiSlider
import zed.rainxch.core.presentation.components.inputs.KomiSwitch
import zed.rainxch.core.presentation.components.inputs.KomiTextField
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.githubstore.core.presentation.res.Res
import zed.rainxch.githubstore.core.presentation.res.proxy_host
import zed.rainxch.githubstore.core.presentation.res.proxy_password
import zed.rainxch.githubstore.core.presentation.res.proxy_port
import zed.rainxch.githubstore.core.presentation.res.proxy_save
import zed.rainxch.githubstore.core.presentation.res.proxy_username
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_concurrency_section
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_custom
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_main_section
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_max_threads_description
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_max_threads_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_mode_http
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_mode_no_proxy
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_mode_socks
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_mode_system
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_overrides_section
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_paste_url
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_scope_discovery_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_scope_download_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_scope_translation_title
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_test
import zed.rainxch.githubstore.core.presentation.res.tweaks_connection_use_main
import zed.rainxch.githubstore.core.presentation.res.tweaks_detail_auto_load_sections_description
import zed.rainxch.githubstore.core.presentation.res.tweaks_detail_auto_load_sections_title
import zed.rainxch.tweaks.presentation.TweaksAction
import zed.rainxch.tweaks.presentation.TweaksState
import zed.rainxch.tweaks.presentation.components.shell.SettingsExpandableRow
import zed.rainxch.tweaks.presentation.components.shell.SettingsGroup
import zed.rainxch.tweaks.presentation.components.shell.SettingsRow
import zed.rainxch.tweaks.presentation.components.shell.SettingsStackedRow
import zed.rainxch.tweaks.presentation.connection.PasteProxyUrlSheet
import zed.rainxch.tweaks.presentation.model.ProxyScopeFormState
import zed.rainxch.tweaks.presentation.model.ProxyType
import kotlin.math.roundToInt

@Composable
fun connectionSectionContent(
    state: TweaksState,
    onAction: (TweaksAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val master = state.masterProxyForm
    val colors = LocalPersonality.current.colors

    Column(modifier = modifier.fillMaxWidth()) {
        SettingsGroup {
        SettingsExpandableRow(
            title = stringResource(Res.string.tweaks_connection_main_section),
            subtitle = proxySummary(master),
            expanded = state.connectionMasterExpanded,
            onToggle = { onAction(TweaksAction.OnConnectionMasterExpandToggle) },
        ) {
            ProxyTypeSegmented(
                selected = master.type,
                onSelected = { onAction(TweaksAction.OnMasterProxyTypeSelected(it)) },
            )
            KomiPresenceSlot(
                visible = master.type == ProxyType.HTTP || master.type == ProxyType.SOCKS,
                mode = KomiPresenceMode.VerticalExpand,
            ) {
                Column {
                    Spacer(Modifier.height(10.dp))
                    ProxyFields(
                        form = master,
                        onHost = { onAction(TweaksAction.OnMasterProxyHostChanged(it)) },
                        onPort = { onAction(TweaksAction.OnMasterProxyPortChanged(it)) },
                        onUser = { onAction(TweaksAction.OnMasterProxyUsernameChanged(it)) },
                        onPass = { onAction(TweaksAction.OnMasterProxyPasswordChanged(it)) },
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KomiButton(
                            onClick = { onAction(TweaksAction.OnConnectionPasteSheetOpen) },
                            label = stringResource(Res.string.tweaks_connection_paste_url),
                            variant = KomiButtonVariant.Outline,
                            size = KomiButtonSize.Sm,
                        )
                        KomiButton(
                            onClick = { onAction(TweaksAction.OnMasterProxyTest) },
                            label = stringResource(Res.string.tweaks_connection_test),
                            variant = KomiButtonVariant.Outline,
                            size = KomiButtonSize.Sm,
                            enabled = !master.isTestInProgress,
                            loading = master.isTestInProgress,
                        )
                        KomiButton(
                            onClick = { onAction(TweaksAction.OnMasterProxySave) },
                            label = stringResource(Res.string.proxy_save),
                            variant = KomiButtonVariant.Primary,
                            size = KomiButtonSize.Sm,
                            enabled = !master.isTestInProgress,
                        )
                    }
                }
            }
        }

        ProxyScope.entries.forEach { scope ->
            val useMain = state.useMain(scope)
            val form = state.formFor(scope)
            SettingsExpandableRow(
                title = scopeTitle(scope),
                subtitle = stringResource(Res.string.tweaks_connection_overrides_section),
                expanded = state.expandedProxyScope == scope,
                onToggle = { onAction(TweaksAction.OnProxyScopeExpandToggle(scope)) },
            ) {
                    KomiSegmented(
                        selected = useMain,
                        onSelect = { onAction(TweaksAction.OnScopeUseMainToggled(scope, it)) },
                        size = KomiIconButtonSize.Sm,
                        fullWidth = true,
                        items =
                            persistentListOf(
                                KomiSegmentedItem(value = true, title = stringResource(Res.string.tweaks_connection_use_main)),
                                KomiSegmentedItem(value = false, title = stringResource(Res.string.tweaks_connection_custom)),
                            ),
                    )
                KomiPresenceSlot(
                    visible = !useMain,
                    mode = KomiPresenceMode.VerticalExpand,
                ) {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        ProxyTypeSegmented(
                            selected = form.type,
                            onSelected = { onAction(TweaksAction.OnProxyTypeSelected(scope, it)) },
                        )
                        KomiPresenceSlot(
                            visible = form.type == ProxyType.HTTP || form.type == ProxyType.SOCKS,
                            mode = KomiPresenceMode.VerticalExpand,
                        ) {
                            Column {
                                Spacer(Modifier.height(10.dp))
                                ProxyFields(
                                    form = form,
                                    onHost = { onAction(TweaksAction.OnProxyHostChanged(scope, it)) },
                                    onPort = { onAction(TweaksAction.OnProxyPortChanged(scope, it)) },
                                    onUser = { onAction(TweaksAction.OnProxyUsernameChanged(scope, it)) },
                                    onPass = { onAction(TweaksAction.OnProxyPasswordChanged(scope, it)) },
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KomiButton(
                                        onClick = { onAction(TweaksAction.OnProxyTest(scope)) },
                                        label = stringResource(Res.string.tweaks_connection_test),
                                        variant = KomiButtonVariant.Outline,
                                        size = KomiButtonSize.Sm,
                                        enabled = !form.isTestInProgress,
                                        loading = form.isTestInProgress,
                                    )
                                    KomiButton(
                                        onClick = { onAction(TweaksAction.OnProxySave(scope)) },
                                        label = stringResource(Res.string.proxy_save),
                                        variant = KomiButtonVariant.Tonal,
                                        size = KomiButtonSize.Sm,
                                        enabled = !form.isTestInProgress,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

        Spacer(Modifier.height(12.dp))
        KomiText(
            text = stringResource(Res.string.tweaks_connection_concurrency_section),
            role = KomiTextRole.SectionTitle,
            color = colors.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
        )
        SettingsGroup {
            SettingsRow(
                title = stringResource(Res.string.tweaks_detail_auto_load_sections_title),
                subtitle = stringResource(Res.string.tweaks_detail_auto_load_sections_description),
                last = false,
                trailing = {
                    KomiSwitch(
                        checked = state.isDetailAutoLoadSectionsEnabled,
                        onCheckedChange = { onAction(TweaksAction.OnDetailAutoLoadSectionsToggled(it)) },
                    )
                },
            )
            SettingsStackedRow(
                title = stringResource(Res.string.tweaks_connection_max_threads_title),
                subtitle = stringResource(Res.string.tweaks_connection_max_threads_description),
                last = true,
                trailingBadge = {
                    KomiText(
                        text = state.maxConcurrentRequests.toString(),
                        role = KomiTextRole.CardTitle,
                        color = colors.primary,
                    )
                },
            ) {
                KomiSlider(
                    value = state.maxConcurrentRequests.toFloat(),
                    onValueChange = { value ->
                        val clamped = value.roundToInt().coerceIn(MIN_CONCURRENT_REQUESTS, MAX_CONCURRENT_REQUESTS)
                        onAction(TweaksAction.OnMaxConcurrentRequestsChanged(clamped))
                    },
                    valueRange = MIN_CONCURRENT_REQUESTS.toFloat()..MAX_CONCURRENT_REQUESTS.toFloat(),
                    steps = MAX_CONCURRENT_REQUESTS - MIN_CONCURRENT_REQUESTS - 1,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (state.connectionPasteSheetOpen) {
        PasteProxyUrlSheet(
            input = state.proxyPasteUrlInput,
            isError = state.proxyPasteUrlError,
            onInputChange = { onAction(TweaksAction.OnProxyPasteUrlChanged(it)) },
            onSubmit = { onAction(TweaksAction.OnProxyPasteUrlSubmit) },
            onDismiss = { onAction(TweaksAction.OnConnectionPasteSheetDismiss) },
        )
    }
}

@Composable
private fun proxySummary(form: ProxyScopeFormState): String =
    when (form.type) {
        ProxyType.NONE -> stringResource(Res.string.tweaks_connection_mode_no_proxy)
        ProxyType.SYSTEM -> stringResource(Res.string.tweaks_connection_mode_system)
        ProxyType.HTTP, ProxyType.SOCKS ->
            (
                if (form.type == ProxyType.HTTP) {
                    stringResource(Res.string.tweaks_connection_mode_http)
                } else {
                    stringResource(Res.string.tweaks_connection_mode_socks)
                }
            ) + form.host.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty()
    }

@Composable
private fun scopeTitle(scope: ProxyScope): String =
    when (scope) {
        ProxyScope.DISCOVERY -> stringResource(Res.string.tweaks_connection_scope_discovery_title)
        ProxyScope.DOWNLOAD -> stringResource(Res.string.tweaks_connection_scope_download_title)
        ProxyScope.TRANSLATION -> stringResource(Res.string.tweaks_connection_scope_translation_title)
    }

@Composable
private fun ProxyTypeSegmented(
    selected: ProxyType,
    onSelected: (ProxyType) -> Unit,
) {
    KomiSegmented(
        selected = selected,
        onSelect = onSelected,
        size = KomiIconButtonSize.Sm,
        fullWidth = true,
        items =
            persistentListOf(
                KomiSegmentedItem(value = ProxyType.NONE, title = stringResource(Res.string.tweaks_connection_mode_no_proxy)),
                KomiSegmentedItem(value = ProxyType.SYSTEM, title = stringResource(Res.string.tweaks_connection_mode_system)),
                KomiSegmentedItem(value = ProxyType.HTTP, title = stringResource(Res.string.tweaks_connection_mode_http)),
                KomiSegmentedItem(value = ProxyType.SOCKS, title = stringResource(Res.string.tweaks_connection_mode_socks)),
            ),
    )
}

@Composable
private fun ProxyFields(
    form: ProxyScopeFormState,
    onHost: (String) -> Unit,
    onPort: (String) -> Unit,
    onUser: (String) -> Unit,
    onPass: (String) -> Unit,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KomiTextField(
            value = form.host,
            onValueChange = onHost,
            modifier = Modifier.weight(2f),
            label = stringResource(Res.string.proxy_host),
        )
        KomiTextField(
            value = form.port,
            onValueChange = onPort,
            modifier = Modifier.weight(1f),
            label = stringResource(Res.string.proxy_port),
            keyboardType = KeyboardType.Number,
        )
    }
    Spacer(Modifier.height(8.dp))
    KomiTextField(
        value = form.username,
        onValueChange = onUser,
        modifier = Modifier.fillMaxWidth(),
        label = stringResource(Res.string.proxy_username),
    )
    Spacer(Modifier.height(8.dp))
    KomiTextField(
        value = form.password,
        onValueChange = onPass,
        modifier = Modifier.fillMaxWidth(),
        label = stringResource(Res.string.proxy_password),
        password = true,
        keyboardType = KeyboardType.Password,
    )
}
