package zed.rainxch.repopages.presentation.code

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject
import zed.rainxch.core.presentation.code.KomiCodeHighlighter
import zed.rainxch.core.presentation.components.buttons.KomiButton
import zed.rainxch.core.presentation.components.buttons.KomiButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiButtonVariant
import zed.rainxch.core.presentation.components.buttons.KomiIconButtonSize
import zed.rainxch.core.presentation.components.buttons.KomiSegmented
import zed.rainxch.core.presentation.components.buttons.KomiSegmentedItem
import zed.rainxch.core.presentation.components.icon.KomiIcon
import zed.rainxch.core.presentation.components.layout.KomiStageRail
import zed.rainxch.core.presentation.components.overlays.KomiDropdown
import zed.rainxch.core.presentation.components.overlays.KomiMenuItem
import zed.rainxch.core.presentation.components.surfaces.KomiSurface
import zed.rainxch.core.presentation.components.surfaces.KomiSurfaceElevation
import zed.rainxch.core.presentation.components.text.KomiText
import zed.rainxch.core.presentation.components.text.KomiTextRole
import zed.rainxch.core.presentation.icons.filled.Folder
import zed.rainxch.core.presentation.icons.outlined.Description
import zed.rainxch.core.presentation.locals.LocalPersonality
import zed.rainxch.core.presentation.locals.LocalStatusColors
import zed.rainxch.core.presentation.locals.rememberSceneResidencyContext
import zed.rainxch.repopages.domain.model.PermissionDelta
import zed.rainxch.repopages.domain.model.RepoCompareResult
import zed.rainxch.repopages.domain.model.RepoFileContent
import zed.rainxch.repopages.domain.model.RepoFileContentStatus
import zed.rainxch.repopages.domain.model.RepoRefItem
import zed.rainxch.repopages.domain.model.RepoTreeEntry
import zed.rainxch.repopages.domain.model.RepoTreeEntryType
import zed.rainxch.repopages.domain.model.UnifiedDiffFile
import zed.rainxch.repopages.domain.repository.RepoPagesRepository

private val CODE_STAGE_MAX_WIDTH = 960.dp

private enum class CodeWorkspaceMode {
    TREE,
    COMPARE,
}

@Suppress("CyclomaticComplexMethod")
@Composable
fun RepoCodePane(
    owner: String,
    repo: String,
    sourceHost: String?,
    defaultBranch: String,
    modifier: Modifier = Modifier,
    installedVersionTag: String? = null,
    initialCompareBase: String? = null,
    initialCompareHead: String? = null,
    repository: RepoPagesRepository = koinInject(),
) {
    val scope = rememberCoroutineScope()
    val residencyContext = rememberSceneResidencyContext()
    val initialMode =
        if (!initialCompareBase.isNullOrBlank() && !initialCompareHead.isNullOrBlank()) {
            CodeWorkspaceMode.COMPARE
        } else {
            CodeWorkspaceMode.TREE
        }
    var mode by remember(owner, repo, sourceHost, initialCompareBase, initialCompareHead) { mutableStateOf(initialMode) }
    var refs by remember(owner, repo, sourceHost) { mutableStateOf<List<RepoRefItem>>(emptyList()) }
    var selectedRef by remember(owner, repo, sourceHost) { mutableStateOf(defaultBranch.ifBlank { "main" }) }
    var currentPath by remember(owner, repo, sourceHost) { mutableStateOf("") }
    var entries by remember(owner, repo, sourceHost) { mutableStateOf<List<RepoTreeEntry>>(emptyList()) }
    var openedFile by remember(owner, repo, sourceHost) { mutableStateOf<RepoFileContent?>(null) }
    var compareBase by remember(owner, repo, sourceHost, initialCompareBase) {
        mutableStateOf(initialCompareBase ?: installedVersionTag.orEmpty())
    }
    var compareHead by remember(owner, repo, sourceHost, initialCompareHead) {
        mutableStateOf(initialCompareHead ?: defaultBranch.ifBlank { "main" })
    }
    var compareResult by remember(owner, repo, sourceHost) { mutableStateOf<RepoCompareResult?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(owner, repo, sourceHost, residencyContext) {
        withContext(residencyContext) {
            repository.listRefs(owner, repo, sourceHost)
        }.onSuccess { list ->
            refs = list
            if (compareBase.isBlank()) compareBase = installedVersionTag ?: list.firstOrNull()?.name.orEmpty()
            if (compareHead.isBlank()) compareHead = defaultBranch.ifBlank { list.firstOrNull()?.name.orEmpty() }
        }
    }

    LaunchedEffect(owner, repo, sourceHost, selectedRef, currentPath, mode, residencyContext) {
        if (mode != CodeWorkspaceMode.TREE) return@LaunchedEffect
        isLoading = true
        errorMsg = null
        openedFile = null
        withContext(residencyContext) {
            repository.getDirectoryEntries(owner, repo, path = currentPath, ref = selectedRef, sourceHost = sourceHost)
        }.onSuccess { list ->
            entries = list.sortedWith(compareBy({ it.type != RepoTreeEntryType.DIR }, { it.name.lowercase() }))
            isLoading = false
        }.onFailure { err ->
            errorMsg = err.message ?: "无法加载目录"
            isLoading = false
        }
    }

    LaunchedEffect(owner, repo, sourceHost, compareBase, compareHead, mode, residencyContext) {
        if (mode != CodeWorkspaceMode.COMPARE || compareBase.isBlank() || compareHead.isBlank()) return@LaunchedEffect
        isLoading = true
        errorMsg = null
        withContext(residencyContext) {
            repository.compareRefs(owner, repo, baseRef = compareBase, headRef = compareHead, sourceHost = sourceHost)
        }.onSuccess { result ->
            compareResult = result
            isLoading = false
        }.onFailure { err ->
            errorMsg = err.message ?: "对比失败"
            isLoading = false
        }
    }

    KomiStageRail(maxWidth = CODE_STAGE_MAX_WIDTH, modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CodeControlHeader(
                mode = mode,
                selectedRef = selectedRef,
                installedVersionTag = installedVersionTag,
                refs = refs,
                currentPath = currentPath,
                compareBase = compareBase,
                compareHead = compareHead,
                onModeChange = { mode = it },
                onSelectRef = {
                    selectedRef = it
                    currentPath = ""
                    openedFile = null
                },
                onBreadcrumbClick = { path ->
                    currentPath = path
                    openedFile = null
                },
                onCompareBaseChange = { compareBase = it },
                onCompareHeadChange = { compareHead = it },
            )
            errorMsg?.let { msg ->
                KomiText(text = msg, role = KomiTextRole.Caption, color = LocalPersonality.current.colors.error)
            }
            when (mode) {
                CodeWorkspaceMode.TREE -> {
                    val file = openedFile
                    if (file != null) {
                        FileViewerCard(file = file, onClose = { openedFile = null })
                    } else {
                        DirectoryListingCard(
                            entries = entries,
                            isLoading = isLoading,
                            onOpenDir = { currentPath = it },
                            onOpenFile = { entry ->
                                scope.launch(residencyContext) {
                                    isLoading = true
                                    errorMsg = null
                                    repository
                                        .getFileContent(owner, repo, entry.path, selectedRef, sourceHost = sourceHost)
                                        .onSuccess { content ->
                                            openedFile = content
                                            isLoading = false
                                        }.onFailure { err ->
                                            errorMsg = err.message ?: "无法读取文件"
                                            isLoading = false
                                        }
                                }
                            },
                        )
                    }
                }

                CodeWorkspaceMode.COMPARE -> {
                    CompareDiffView(result = compareResult, isLoading = isLoading)
                }
            }
        }
    }
}

@Composable
private fun CodeControlHeader(
    mode: CodeWorkspaceMode,
    selectedRef: String,
    installedVersionTag: String?,
    refs: List<RepoRefItem>,
    currentPath: String,
    compareBase: String,
    compareHead: String,
    onModeChange: (CodeWorkspaceMode) -> Unit,
    onSelectRef: (String) -> Unit,
    onBreadcrumbClick: (String) -> Unit,
    onCompareBaseChange: (String) -> Unit,
    onCompareHeadChange: (String) -> Unit,
) {
    val refMenuItems =
        remember(refs, installedVersionTag, selectedRef) {
            buildList {
                if (!installedVersionTag.isNullOrBlank()) {
                    add(KomiMenuItem(id = installedVersionTag, label = "当前本机已装版本 ($installedVersionTag)"))
                }
                refs.forEach { ref ->
                    if (ref.name != installedVersionTag) {
                        add(KomiMenuItem(id = ref.name, label = "${ref.name} (${ref.kind.name})"))
                    }
                }
                if (none { it.id == selectedRef }) {
                    add(KomiMenuItem(id = selectedRef, label = selectedRef))
                }
            }.toImmutableList()
        }

    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KomiSegmented(
                    selected = mode,
                    onSelect = onModeChange,
                    size = KomiIconButtonSize.Sm,
                    items =
                        persistentListOf(
                            KomiSegmentedItem(value = CodeWorkspaceMode.TREE, title = "源码树"),
                            KomiSegmentedItem(value = CodeWorkspaceMode.COMPARE, title = "Tag 对比"),
                        ),
                )
                if (mode == CodeWorkspaceMode.TREE) {
                    KomiDropdown(
                        entries = refMenuItems,
                        value = selectedRef,
                        onSelect = { onSelectRef(it.id) },
                        trigger = { onClick ->
                            KomiButton(
                                onClick = onClick,
                                label = if (selectedRef == installedVersionTag) "已装: $selectedRef" else selectedRef,
                                variant = KomiButtonVariant.Outline,
                                size = KomiButtonSize.Sm,
                            )
                        },
                    )
                } else {
                    KomiDropdown(
                        entries = refMenuItems,
                        value = compareBase,
                        onSelect = { onCompareBaseChange(it.id) },
                        trigger = { onClick ->
                            KomiButton(
                                onClick = onClick,
                                label = "Base: ${compareBase.ifBlank { "选择" }}",
                                variant = KomiButtonVariant.Outline,
                                size = KomiButtonSize.Sm,
                            )
                        },
                    )
                    KomiDropdown(
                        entries = refMenuItems,
                        value = compareHead,
                        onSelect = { onCompareHeadChange(it.id) },
                        trigger = { onClick ->
                            KomiButton(
                                onClick = onClick,
                                label = "Head: ${compareHead.ifBlank { "选择" }}",
                                variant = KomiButtonVariant.Tonal,
                                size = KomiButtonSize.Sm,
                            )
                        },
                    )
                }
            }
            if (mode == CodeWorkspaceMode.TREE) {
                BreadcrumbRow(currentPath = currentPath, onBreadcrumbClick = onBreadcrumbClick)
            }
        }
    }
}

@Composable
private fun BreadcrumbRow(
    currentPath: String,
    onBreadcrumbClick: (String) -> Unit,
) {
    val parts = currentPath.split('/').filter { it.isNotBlank() }
    val colors = LocalPersonality.current.colors
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KomiText(
            text = "根目录",
            role = KomiTextRole.Caption,
            color = colors.primary,
            modifier = Modifier.clickable { onBreadcrumbClick("") }.padding(horizontal = 4.dp, vertical = 2.dp),
        )
        parts.forEachIndexed { index, segment ->
            val targetPath = parts.take(index + 1).joinToString("/")
            KomiText(text = "/", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
            KomiText(
                text = segment,
                role = KomiTextRole.Caption,
                color = if (index == parts.lastIndex) colors.onSurface else colors.primary,
                modifier = Modifier.clickable { onBreadcrumbClick(targetPath) }.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun DirectoryListingCard(
    entries: List<RepoTreeEntry>,
    isLoading: Boolean,
    onOpenDir: (String) -> Unit,
    onOpenFile: (RepoTreeEntry) -> Unit,
) {
    val colors = LocalPersonality.current.colors
    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (isLoading && entries.isEmpty()) {
                KomiText(
                    text = "加载目录中...",
                    role = KomiTextRole.Caption,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(10.dp),
                )
                return@Column
            }
            if (entries.isEmpty()) {
                KomiText(text = "目录为空", role = KomiTextRole.Caption, color = colors.onSurfaceVariant, modifier = Modifier.padding(10.dp))
                return@Column
            }
            entries.forEach { entry ->
                val isDir = entry.type == RepoTreeEntryType.DIR
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(LocalPersonality.current.shape.cornerSmall))
                            .clickable { if (isDir) onOpenDir(entry.path) else onOpenFile(entry) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KomiIcon(
                        imageVector = if (isDir) Icons.Filled.Folder else Icons.Outlined.Description,
                        contentDescription = null,
                        tint = if (isDir) colors.primary else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    KomiText(
                        text = entry.name,
                        role = KomiTextRole.Label,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (!isDir && entry.sizeBytes > 0L) {
                        KomiText(text = "${entry.sizeBytes} B", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun FileViewerCard(
    file: RepoFileContent,
    onClose: () -> Unit,
) {
    val colors = LocalPersonality.current.colors
    val isDark = isSystemInDarkTheme()
    val highlightedLines =
        remember(file.text, file.path, isDark) {
            if (file.status == RepoFileContentStatus.TEXT && !file.text.isNullOrEmpty()) {
                KomiCodeHighlighter.highlightLines(file.text.orEmpty(), file.path, isDark)
            } else {
                emptyList()
            }
        }

    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KomiText(
                    text = file.path,
                    role = KomiTextRole.Label,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                KomiButton(onClick = onClose, label = "返回目录", variant = KomiButtonVariant.Text, size = KomiButtonSize.Sm)
            }
            when (file.status) {
                RepoFileContentStatus.TOO_LARGE -> {
                    KomiText(
                        text = "文件超过 512KB (${file.sizeBytes} B)，已折叠以防止内存占用过高。",
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                }

                RepoFileContentStatus.BINARY -> {
                    KomiText(
                        text = "二进制文件 (${file.sizeBytes} B)，不支持文本预览。",
                        role = KomiTextRole.Body,
                        color = colors.onSurfaceVariant,
                    )
                }

                RepoFileContentStatus.TEXT -> {
                    Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 520.dp),
                            verticalArrangement = Arrangement.spacedBy(1.dp),
                        ) {
                            itemsIndexed(highlightedLines) { idx, line ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    KomiText(
                                        text = AnnotatedString("${idx + 1}", SpanStyle(fontFamily = FontFamily.Monospace)),
                                        role = KomiTextRole.Caption,
                                        color = colors.onSurfaceVariant,
                                    )
                                    KomiText(
                                        text = line,
                                        role = KomiTextRole.Caption,
                                        color = colors.onSurface,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompareDiffView(
    result: RepoCompareResult?,
    isLoading: Boolean,
) {
    val colors = LocalPersonality.current.colors
    if (isLoading && result == null) {
        KomiText(text = "正在计算版本差异...", role = KomiTextRole.Body, color = colors.onSurfaceVariant)
        return
    }
    if (result == null) {
        KomiText(text = "请选择 Base 与 Head 标签查看改动", role = KomiTextRole.Body, color = colors.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (result.permissionDelta.hasChanges) {
            PermissionDeltaBanner(result.permissionDelta)
        }
        KomiText(
            text = "${result.baseRef} -> ${result.headRef} · ${result.totalCommits} commits · ${result.files.size} files",
            role = KomiTextRole.Caption,
            color = colors.onSurfaceVariant,
        )
        result.files.forEach { file ->
            UnifiedDiffFileCard(file = file)
        }
    }
}

@Composable
private fun PermissionDeltaBanner(delta: PermissionDelta) {
    val colors = LocalPersonality.current.colors
    val statusColors = LocalStatusColors.current
    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            KomiText(text = "AndroidManifest 权限变更提醒", role = KomiTextRole.Label, color = statusColors.statusWarning)
            if (delta.addedPermissions.isNotEmpty()) {
                KomiText(
                    text = "新增: ${delta.addedPermissions.joinToString(", ")}",
                    role = KomiTextRole.Caption,
                    color = colors.error,
                )
            }
            if (delta.removedPermissions.isNotEmpty()) {
                KomiText(
                    text = "移除: ${delta.removedPermissions.joinToString(", ")}",
                    role = KomiTextRole.Caption,
                    color = statusColors.statusReady,
                )
            }
        }
    }
}

@Composable
private fun UnifiedDiffFileCard(file: UnifiedDiffFile) {
    val colors = LocalPersonality.current.colors
    val colorScheme = MaterialTheme.colorScheme
    val lines = remember(file.patch) { if (file.patch.isEmpty()) emptyList() else file.patch.split('\n') }

    KomiSurface(modifier = Modifier.fillMaxWidth(), elevation = KomiSurfaceElevation.Card) {
        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                KomiText(
                    text = file.path,
                    role = KomiTextRole.Label,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                KomiText(text = "+${file.additions} / -${file.deletions}", role = KomiTextRole.Caption, color = colors.onSurfaceVariant)
            }
            if (lines.isNotEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        itemsIndexed(lines) { _, line ->
                            val kind = KomiCodeHighlighter.classifyDiffLine(line)
                            val bg = KomiCodeHighlighter.diffLineBackground(kind, colorScheme)
                            val fg = KomiCodeHighlighter.diffLineContentColor(kind, colorScheme)
                            KomiText(
                                text = AnnotatedString(line, SpanStyle(fontFamily = FontFamily.Monospace)),
                                role = KomiTextRole.Caption,
                                color = fg,
                                maxLines = 1,
                                modifier = Modifier.background(bg).padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
