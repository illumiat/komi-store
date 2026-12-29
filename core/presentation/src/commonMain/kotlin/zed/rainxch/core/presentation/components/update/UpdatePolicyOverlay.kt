package zed.rainxch.core.presentation.components.update

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.containers.KomiExpandableSlot
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.inputs.KomiSwitch
import zed.rainxch.core.presentation.components.inputs.KomiTextField
import zed.rainxch.core.presentation.components.overlays.KomiAdaptiveOverlay
import zed.rainxch.core.presentation.components.overlays.rememberOverlayDismiss
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.spacing.Spacing

// Pure UI state model for the 4-in-1 update and asset-selection policy sheet shared by Apps and Details.
// Mutations stay strictly in each feature ViewModel via InstalledAppsRepository -> UpdateStore.
@Immutable
data class UpdatePolicyState(
    val appName: String,
    val packageName: String,
    val updateCheckEnabled: Boolean,
    val includePreReleases: Boolean,
    val detectAssetRebuilds: Boolean,
    val preferredVariant: String?,
    val assetFilter: String,
    val assetFilterFallbackEnabled: Boolean = true,
)

@Immutable
data class UpdatePolicyCallbacks(
    val onDismiss: () -> Unit,
    val onToggleUpdateCheck: (Boolean) -> Unit,
    val onTogglePreReleases: (Boolean) -> Unit,
    val onToggleDetectRebuilds: (Boolean) -> Unit,
    val onOpenVariantPicker: (() -> Unit)? = null,
    val onResetVariant: (() -> Unit)? = null,
    val onAssetFilterChanged: ((String) -> Unit)? = null,
    val onToggleAssetFilterFallback: ((Boolean) -> Unit)? = null,
    val onSaveAssetFilter: (() -> Unit)? = null,
    val onClearAssetFilter: (() -> Unit)? = null,
)

@Composable
fun UpdatePolicyOverlay(
    policy: UpdatePolicyState,
    callbacks: UpdatePolicyCallbacks,
    modifier: Modifier = Modifier,
) {
    val colors = LocalPersonality.current.colors
    var advancedExpanded by remember(policy.packageName) { mutableStateOf(false) }

    KomiAdaptiveOverlay(
        onDismissRequest = callbacks.onDismiss,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                KomiText(
                    text = "更新与选包设置",
                    role = KomiTextRole.CardTitle,
                    color = colors.onSurface,
                )
                KomiText(
                    text = "${policy.appName} · ${policy.packageName}",
                    role = KomiTextRole.Caption,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            PolicyToggleRow(
                title = "自动检查更新",
                subtitle = "关闭后将不再后台轮询此应用的新版本",
                checked = policy.updateCheckEnabled,
                onCheckedChange = callbacks.onToggleUpdateCheck,
            )
            PolicyToggleRow(
                title = "接收预发布 / 每晚构建",
                subtitle = "包含 Alpha、Beta、RC 或 Nightly 标签",
                checked = policy.includePreReleases,
                onCheckedChange = callbacks.onTogglePreReleases,
            )
            PolicyToggleRow(
                title = "检测同版本原地重建",
                subtitle = "对比 SHA-256 哈希识别同版本号重打包资产",
                checked = policy.detectAssetRebuilds,
                onCheckedChange = callbacks.onToggleDetectRebuilds,
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    KomiText(text = "变体锁定", role = KomiTextRole.ItemTitle, color = colors.onSurface)
                    KomiText(
                        text = policy.preferredVariant?.takeIf { it.isNotBlank() } ?: "自动匹配最佳资产",
                        role = KomiTextRole.Caption,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (!policy.preferredVariant.isNullOrBlank() && callbacks.onResetVariant != null) {
                    KomiButton(
                        onClick = callbacks.onResetVariant,
                        label = "恢复自动",
                        variant = KomiButtonVariant.Text,
                        size = KomiButtonSize.Sm,
                    )
                }
                if (callbacks.onOpenVariantPicker != null) {
                    KomiButton(
                        onClick = callbacks.onOpenVariantPicker,
                        label = "选择",
                        variant = KomiButtonVariant.Tonal,
                        size = KomiButtonSize.Sm,
                    )
                }
            }

            if (callbacks.onAssetFilterChanged != null) {
                HorizontalDivider(color = colors.divider)
                KomiExpandableSlot(
                    expanded = advancedExpanded,
                    header = { chevronDegrees ->
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { advancedExpanded = !advancedExpanded }
                                    .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            KomiText(
                                text = "高级正则资产过滤",
                                role = KomiTextRole.Label,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            KomiIcon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.graphicsLayer { rotationZ = chevronDegrees() },
                            )
                        }
                    },
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        KomiTextField(
                            value = policy.assetFilter,
                            onValueChange = callbacks.onAssetFilterChanged,
                            placeholder = "例如：.*arm64.*foss\\.apk",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (callbacks.onToggleAssetFilterFallback != null) {
                            PolicyToggleRow(
                                title = "未命中时回退默认匹配",
                                subtitle = "正则未匹配任何资产时回退到系统推荐包",
                                checked = policy.assetFilterFallbackEnabled,
                                onCheckedChange = callbacks.onToggleAssetFilterFallback,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            if (callbacks.onClearAssetFilter != null) {
                                KomiButton(
                                    onClick = callbacks.onClearAssetFilter,
                                    label = "清空",
                                    variant = KomiButtonVariant.Text,
                                    size = KomiButtonSize.Sm,
                                )
                            }
                            if (callbacks.onSaveAssetFilter != null) {
                                KomiButton(
                                    onClick = callbacks.onSaveAssetFilter,
                                    label = "保存规则",
                                    variant = KomiButtonVariant.Primary,
                                    size = KomiButtonSize.Sm,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            val dismiss = rememberOverlayDismiss(callbacks.onDismiss)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                KomiButton(
                    onClick = dismiss,
                    label = "完成",
                    variant = KomiButtonVariant.Text,
                    size = KomiButtonSize.Sm,
                )
            }
        }
    }
}

@Composable
private fun PolicyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onCheckedChange(!checked) }
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            KomiText(text = title, role = KomiTextRole.ItemTitle, color = colors.onSurface)
            KomiText(text = subtitle, role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
        }
        KomiSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
