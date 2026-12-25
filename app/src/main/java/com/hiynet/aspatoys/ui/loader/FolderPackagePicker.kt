package com.hiynet.aspatoys.ui.loader

import com.hiynet.aspatoys.ui.components.ToysAlertDialog
import com.hiynet.aspatoys.ui.components.ToysPopover
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.installer.FolderPackageResolver
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 一次目录读取的结果；列表交叉过渡按 [path] 区分新旧两页，旧页在新结果到来前保持原样。 */
private data class FolderListing(val path: String, val folders: List<String>, val error: String?)

/** 从游戏数据目录里挑包名文件夹；应用列表里找不到目标时用。 */
@Composable
internal fun FolderPackagePickerDialog(
    currentPackage: String,
    canBrowseFolders: Boolean,
    recognizedPackages: Set<String>,
    onSelect: (String) -> Unit,
    onOpenSystemFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val reducedMotion = rememberReducedMotion()
    var currentPath by remember { mutableStateOf(FolderPackageResolver.DefaultDataRoot) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(canBrowseFolders) }
    var listing by remember { mutableStateOf<FolderListing?>(null) }

    LaunchedEffect(currentPath, canBrowseFolders, recognizedPackages) {
        if (!canBrowseFolders) {
            listing = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val path = currentPath
        val (listed, err) = withContext(Dispatchers.IO) {
            val fs = ShizukuLoaderFs()
            val dirs = runCatching { fs.listDirectories(path) }.getOrElse { error ->
                return@withContext emptyList<String>() to (error.message ?: "读取文件夹失败")
            }
            val names = dirs.map { it.trimEnd('/').substringAfterLast('/') }
            FolderPackageResolver.sortFolders(names, recognizedPackages) to fs.lastError
        }
        listing = FolderListing(path, listed, err)
        loading = false
    }

    val trimmed = query.trim()
    val parent = remember(currentPath) { FolderPackageResolver.parentPath(currentPath) }
    val pathPackage = remember(currentPath) { FolderPackageResolver.fromPath(currentPath) }
    fun navigate(path: String) {
        currentPath = path
        query = ""
    }

    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择包体文件夹") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FolderBreadcrumb(
                    path = currentPath,
                    enabled = canBrowseFolders && !loading,
                    reducedMotion = reducedMotion,
                    onNavigate = ::navigate,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { parent?.let(::navigate) },
                        enabled = canBrowseFolders && parent != null && !loading,
                    ) { Text("上一级") }
                    OutlinedButton(
                        onClick = onOpenSystemFolder,
                    ) { Text("系统文件夹") }
                }
                if (canBrowseFolders) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("筛选当前目录文件夹") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!canBrowseFolders) {
                    Text(
                        "未连接 Shizuku / Root，无法直接浏览 /sdcard/Android/data，请先授权或点击上方「系统文件夹」选择 com. 开头的包名目录。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    if (loading) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("正在读取文件夹…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    // 目录列表交叉过渡（demo-12）：往下钻新页从右滑入，往上走从左滑入；新结果到之前旧页淡着留在原地。
                    AnimatedContent(
                        targetState = listing,
                        contentKey = { it?.path },
                        transitionSpec = {
                            if (reducedMotion || initialState == null) {
                                // 第一页（或系统关闭动画）只淡入，不从侧面滑进来。
                                fadeIn(tween(ToysMotion.Fast)).togetherWith(fadeOut(tween(ToysMotion.Fast)))
                            } else {
                                val deeper = folderDepth(targetState?.path) >= folderDepth(initialState?.path)
                                val sign = if (deeper) 1 else -1
                                (slideInHorizontally(FolderSpring) { sign * it / 4 } + fadeIn(tween(ToysMotion.Enter)))
                                    .togetherWith(slideOutHorizontally(FolderSpring) { -sign * it / 5 } + fadeOut(tween(ToysMotion.Fast)))
                            }.using(SizeTransform(clip = true))
                        },
                        label = "folder-listing",
                        modifier = Modifier.graphicsLayer { alpha = if (loading) 0.55f else 1f },
                    ) { page ->
                        if (page != null) {
                            FolderListPage(
                                page = page,
                                query = trimmed,
                                currentPackage = currentPackage,
                                recognizedPackages = recognizedPackages,
                                enabled = !loading && page.path == currentPath,
                                onSelect = onSelect,
                                onOpen = { folder ->
                                    navigate(if (page.path == "/") "/$folder" else "${page.path.trimEnd('/')}/$folder")
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = pathPackage != null,
                onClick = { pathPackage?.let(onSelect) },
            ) { Text("选择当前文件夹") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 一页目录内容：筛选后的文件夹行，或空 / 出错提示。 */
@Composable
private fun FolderListPage(
    page: FolderListing,
    query: String,
    currentPackage: String,
    recognizedPackages: Set<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    onOpen: (String) -> Unit,
) {
    val filtered = remember(page, query) {
        if (query.isEmpty()) page.folders
        else page.folders.filter { it.contains(query, ignoreCase = true) }
    }
    val errorText = page.error
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (errorText != null && filtered.isEmpty()) {
            Text(
                "读取目录失败：$errorText",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (filtered.isEmpty()) {
            Text(
                if (query.isEmpty()) "当前目录下没有子文件夹，可点「上一级」或「系统文件夹」。"
                else "没有匹配 \"$query\" 的文件夹。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            if (errorText != null) {
                Text(
                    errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                filtered.forEach { folder ->
                    val selectable = FolderPackageResolver.isSelectableComFolder(folder)
                    val recognized = folder in recognizedPackages || AndroidPaths.isGamePackage(folder)
                    val selected = selectable && folder == currentPackage
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ToysShape.Small)
                            .background(
                                if (selected) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerLow,
                            )
                            .clickable(enabled = enabled) {
                                if (selectable) onSelect(folder) else onOpen(folder)
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            folder,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (selected || selectable) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text(
                            when {
                                recognized -> "已识别 · 选择"
                                selectable -> "选择"
                                else -> "打开"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                recognized || selectable -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun folderDepth(path: String?): Int =
    path?.trim()?.split('/', '\\')?.count { it.isNotEmpty() } ?: 0

/** 面包屑的一段：显示名与它对应的完整路径。 */
private data class PathCrumb(val name: String, val path: String)

private fun pathCrumbs(path: String): List<PathCrumb> {
    val parts = path.trim().split('/', '\\').filter { it.isNotEmpty() }
    val crumbs = mutableListOf(PathCrumb("/", "/"))
    var acc = ""
    parts.forEach { part ->
        acc += "/$part"
        crumbs += PathCrumb(part, acc)
    }
    return crumbs
}

/**
 * 目录面包屑（demo-12）：每一段都能点回去；超过 3 段时把中间的祖先收进「···」，
 * 点开后从按钮左上角以锚定弹簧（0.92 → 1，stiffness 520 / damping 36）弹出浮层，选中即跳转并轻缩消失。
 */
@Composable
private fun FolderBreadcrumb(
    path: String,
    enabled: Boolean,
    reducedMotion: Boolean,
    onNavigate: (String) -> Unit,
) {
    val crumbs = remember(path) { pathCrumbs(path) }
    val collapsed = crumbs.size > 3
    val hidden = if (collapsed) crumbs.subList(1, crumbs.size - 2) else emptyList()
    val shown = if (collapsed) listOf(crumbs.first()) + crumbs.takeLast(2) else crumbs
    var popoverOpen by remember { mutableStateOf(false) }
    LaunchedEffect(path) { popoverOpen = false }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        shown.forEachIndexed { index, crumb ->
            if (index > 0) CrumbSeparator()
            if (collapsed && index == 1) {
                Box {
                    CrumbChip(text = "···", enabled = enabled, emphasized = popoverOpen) { popoverOpen = !popoverOpen }
                    ToysPopover(
                        open = popoverOpen && enabled,
                        onDismiss = { popoverOpen = false },
                    ) {
                        hidden.forEach { entry ->
                            Text(
                                entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ToysShape.Small)
                                    .clickable {
                                        popoverOpen = false
                                        onNavigate(entry.path)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
                CrumbSeparator()
            }
            val last = index == shown.lastIndex
            if (last) {
                Text(
                    crumb.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp, vertical = 3.dp),
                )
            } else {
                CrumbChip(text = crumb.name, enabled = enabled) { onNavigate(crumb.path) }
            }
        }
    }
}

@Composable
private fun CrumbSeparator() {
    Icon(
        painter = painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        modifier = Modifier.size(12.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
    )
}

@Composable
private fun CrumbChip(text: String, enabled: Boolean, emphasized: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        color = if (enabled) scheme.primary else scheme.onSurfaceVariant,
        maxLines = 1,
        modifier = Modifier
            .clip(ToysShape.Small)
            .background(if (emphasized) scheme.primary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp),
    )
}

/** 目录列表交叉滑移（demo-12：520 / 36）。 */
private val FolderSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
