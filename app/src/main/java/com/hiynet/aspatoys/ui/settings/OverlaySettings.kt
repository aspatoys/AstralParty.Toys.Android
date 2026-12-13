package com.hiynet.aspatoys.ui.settings

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.OverlayGroup
import com.hiynet.aspatoys.data.settings.OverlayOptions
import com.hiynet.aspatoys.data.settings.OverlayOptionsStore
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.theme.ToysMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun OverlaySettings(settings: AppSettings) {
    val context = LocalContext.current.applicationContext
    val store = remember { OverlayOptionsStore(context) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    var value by remember { mutableStateOf(OverlayOptions()) }
    var busy by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf("") }
    var mods by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var newName by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf<String?>(null) }
    // 分组本身没有 id：界面另配一列稳定 key，跟着上移 / 下移 / 删除同步变动，重排动画才能认出“谁是谁”。
    var keySeed by remember { mutableLongStateOf(0L) }
    var groupKeys by remember { mutableStateOf(emptyList<Long>()) }
    /** 展开中的分组（手风琴，一次只开一个）。 */
    var expandedKey by remember { mutableStateOf<Long?>(null) }
    /** 截止到这个时刻前发生的位置变化才做重排动画；展开收起、进度条出现等引起的位移直接落位。 */
    var reorderArmedUntil by remember { mutableLongStateOf(0L) }
    val root = settings.loaderRootPath

    fun freshKeys(count: Int): List<Long> = List(count) { keySeed + it }.also { keySeed += count }

    /** 整体替换分组（读取 / 保存回读）：数量变了就重新配 key。 */
    fun adoptGroups(next: OverlayOptions) {
        if (next.groups.size != groupKeys.size) {
            groupKeys = freshKeys(next.groups.size)
            expandedKey = null
        }
        value = next
    }

    /** 上移 / 下移 / 删除：分组与 key 一起变，并给接下来这一帧的位置变化开重排动画。 */
    fun reorder(groups: List<OverlayGroup>, keys: List<Long>) {
        reorderArmedUntil = SystemClock.uptimeMillis() + ReorderArmMillis
        groupKeys = keys
        value = value.copy(groups = groups)
    }

    suspend fun load() {
        busy = true
        try {
            val loaded = withContext(Dispatchers.IO) { store.read(root) }
            groupKeys = freshKeys(loaded.groups.size)
            expandedKey = null
            value = loaded
            mods = withContext(Dispatchers.IO) {
                AppContainer(context).loader.scan().entries.map { it.id to it.shownName }
                    .filter { it.first != "SpeedHackMod" }.distinctBy { it.first }
            }
        } catch (error: Exception) { notice = error.message ?: "读取失败。" }
        finally { busy = false }
    }
    LaunchedEffect(root) { load() }
    fun save() {
        busy = true
        val snapshot = value.normalized()
        scope.launch {
            try {
                val (synced, saved) = withContext(Dispatchers.IO) { store.save(root, snapshot) to store.read(root) }
                adoptGroups(saved)
                notice = if (synced) "已同步到游戏，约一秒后生效。首次使用新版请先更新悬浮窗并重启游戏。"
                    else "已保存在 APK，连接 Shizuku / Root 并安装加载器后，重开应用即可同步。"
            } catch (error: Exception) { notice = "已保存在 APK；同步失败：${error.message}。连接后会重试。" }
            finally { busy = false }
        }
    }
    Text("侧栏分组与统一大小", style = MaterialTheme.typography.titleLarge)
    Text("六页侧栏与主框独立显示。透明度请在游戏悬浮窗侧栏的「设置」中调整。")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("统一大小 ${(value.width * 100).toInt()}%")
        Slider(value.width, { value = value.copy(width = it, height = it) }, enabled = !busy, valueRange = 0.65f..1.6f)
        OutlinedButton(enabled = !busy, onClick = { value = value.copy(width = 1f, height = 1f) }) { Text("恢复默认大小") }
        Text("字体大小 ${(value.fontScale * 100).toInt()}%")
        Slider(value.fontScale, { value = value.copy(fontScale = it) }, enabled = !busy, valueRange = 0.8f..1.4f)
        Text(
            if (value.idleSeconds <= 0f) "闲置淡出 已关闭"
            else "闲置淡出 闲置 ${value.idleSeconds.toInt()} 秒后变淡"
        )
        Slider(value.idleSeconds, { value = value.copy(idleSeconds = it) }, enabled = !busy, valueRange = 0f..15f)
        Text("闲置浓度 ${(value.idleOpacity * 100).toInt()}%")
        Slider(value.idleOpacity, { value = value.copy(idleOpacity = it) }, enabled = !busy, valueRange = 0.15f..1f)
        Text("自定义分组", style = MaterialTheme.typography.titleMedium)
        Text("保留已有分组数据；新版侧栏固定为六页，分组不会改变导航顺序。")
        value.groups.forEachIndexed { index, group ->
            val groupKey = groupKeys.getOrNull(index) ?: (-1L - index)
            key(groupKey) {
                OverlayGroupCard(
                    index = index,
                    group = group,
                    expanded = expandedKey == groupKey,
                    busy = busy,
                    canMoveUp = index > 0,
                    canMoveDown = index < value.groups.lastIndex,
                    reducedMotion = reducedMotion,
                    onToggle = { expandedKey = if (expandedKey == groupKey) null else groupKey },
                    onRename = { text ->
                        value = value.copy(groups = value.groups.toMutableList().apply { set(index, group.copy(name = text.take(30))) })
                    },
                    onMoveUp = {
                        reorder(
                            value.groups.toMutableList().apply { add(index - 1, removeAt(index)) },
                            groupKeys.toMutableList().apply { add(index - 1, removeAt(index)) },
                        )
                    },
                    onMoveDown = {
                        reorder(
                            value.groups.toMutableList().apply { add(index + 1, removeAt(index)) },
                            groupKeys.toMutableList().apply { add(index + 1, removeAt(index)) },
                        )
                    },
                    onDelete = {
                        if (expandedKey == groupKey) expandedKey = null
                        reorder(
                            value.groups.filterIndexed { i, _ -> i != index },
                            groupKeys.filterIndexed { i, _ -> i != index },
                        )
                    },
                    modifier = Modifier.reorderPlacement(armedUntil = reorderArmedUntil, enabled = !reducedMotion),
                )
            }
        }
        OutlinedTextField(newName, { newName = it.take(30) }, enabled = !busy, label = { Text("新分组名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedButton(enabled = !busy && value.groups.size < 8 && newName.isNotBlank(), onClick = {
            val addedKey = freshKeys(1).single()
            groupKeys = groupKeys + addedKey
            value = value.copy(groups = value.groups + OverlayGroup(newName.trim())); newName = ""
        }) { Text("添加分组（最多 8 个）") }
        val available = (mods + value.groups.flatMap { group -> group.mods.map { it to it } }).distinctBy { it.first }.sortedBy { it.second }
        if (available.isEmpty()) Text("连接加载器后点「重新读取」，即可为已安装模组分组。")
        available.forEach { (id, name) ->
            val assigned = value.groups.indexOfFirst { id in it.mods }
            Column {
                Text(name, style = MaterialTheme.typography.bodyLarge)
                Text(id, style = MaterialTheme.typography.bodySmall)
                Box {
                    OutlinedButton(enabled = !busy, onClick = { menu = id }) { Text(value.groups.getOrNull(assigned)?.name ?: "其他") }
                    DropdownMenu(expanded = menu == id, onDismissRequest = { menu = null }) {
                        (listOf(-1) + value.groups.indices).forEach { index ->
                            DropdownMenuItem(text = { Text(value.groups.getOrNull(index)?.name ?: "其他") }, onClick = {
                                value = value.copy(groups = value.groups.mapIndexed { i, group ->
                                    group.copy(mods = group.mods.filterNot { it == id } + if (i == index) listOf(id) else emptyList())
                                }); menu = null
                            })
                        }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = ::save) { Text("保存并同步") }
            OutlinedButton(enabled = !busy, onClick = { scope.launch { load() } }) { Text("重新读取") }
        }
        if (notice.isNotEmpty()) Text(notice)
    }
}

/**
 * 一个自定义分组的手风琴卡片（demo-09）。
 *
 * 收起时只显示序号、名称和模组数；点开后以面板弹簧展开高度、正文轻推淡入，箭头同步旋转。
 * 展开态卡片底色换成主题强调色，和其余收起的卡片区分开。
 */
@Composable
private fun OverlayGroupCard(
    index: Int,
    group: OverlayGroup,
    expanded: Boolean,
    busy: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    reducedMotion: Boolean,
    onToggle: () -> Unit,
    onRename: (String) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (expanded) scheme.secondaryContainer.copy(alpha = 0.55f) else scheme.surfaceContainerLow,
        animationSpec = tween(ToysMotion.Enter),
        label = "group-container",
    )
    // 右箭头转 90° 朝下表示可展开，再转半圈朝上表示可收起。
    val arrow by animateFloatAsState(
        targetValue = if (expanded) 270f else 90f,
        animationSpec = if (reducedMotion) tween(0) else ArrowSpring,
        label = "group-arrow",
    )
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = container,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = if (expanded) 0.8f else 0.5f)),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .clickable(onClickLabel = if (expanded) "收起分组" else "展开分组", onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "分组 ${index + 1} · ${group.mods.size} 个模组",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                    )
                    Text(
                        group.name.ifBlank { "未命名分组" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp).rotate(arrow),
                    tint = scheme.onSurfaceVariant,
                )
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) EnterTransition.None
                else expandVertically(AccordionSizeSpring, expandFrom = Alignment.Top) +
                    fadeIn(tween(ToysMotion.Enter)) +
                    slideInVertically(AccordionOffsetSpring) { -it / 10 },
                exit = if (reducedMotion) ExitTransition.None
                else shrinkVertically(AccordionSizeSpring, shrinkTowards = Alignment.Top) + fadeOut(tween(ToysMotion.Fast)),
            ) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    OutlinedTextField(
                        group.name,
                        onRename,
                        enabled = !busy,
                        label = { Text("分组 ${index + 1}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy && canMoveUp, onClick = onMoveUp) { Text("上移") }
                        TextButton(enabled = !busy && canMoveDown, onClick = onMoveDown) { Text("下移") }
                        TextButton(enabled = !busy, onClick = onDelete) { Text("删除分组") }
                    }
                }
            }
        }
    }
}

/**
 * 分组重排的物理合拢（demo-11，只取 layout 重排）：上移 / 下移 / 删除后，位置变了的卡片
 * 从原位置带弹簧滑到新位置，删除留下的空隙由后面的卡片合拢。
 *
 * 只在 [armedUntil] 之前的位置变化做动画；其余位移（展开收起、进度条出现）直接落位，免得和手风琴互相拖拽。
 * 位移在放置阶段算出并当帧生效，不会先闪到新位置再跳回。
 */
@Composable
private fun Modifier.reorderPlacement(armedUntil: Long, enabled: Boolean): Modifier {
    val scope = rememberCoroutineScope()
    var target by remember { mutableStateOf<IntOffset?>(null) }
    val holder = remember { PlacementHolder() }
    val shift = remember { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
    return this
        .onPlaced { target = it.positionInParent().round() }
        .offset {
            val current = target ?: return@offset IntOffset.Zero
            val last = holder.lastTarget
            holder.lastTarget = current
            if (last != null && last != current && enabled && SystemClock.uptimeMillis() < armedUntil) {
                val start = shift.value + (last - current)
                holder.immediate = start
                scope.launch {
                    shift.snapTo(start)
                    holder.immediate = null
                    shift.animateTo(IntOffset.Zero, ReorderSpring)
                }
            }
            holder.immediate ?: shift.value
        }
}

/** [reorderPlacement] 在放置阶段用的可变记录（不参与重组）。 */
private class PlacementHolder {
    var lastTarget: IntOffset? = null
    var immediate: IntOffset? = null
}

/** 重排动画的有效窗口（毫秒）。 */
private const val ReorderArmMillis = 450L

/** 重排弹簧（demo-11：stiffness 520 / damping 36）。 */
private val ReorderSpring = spring(dampingRatio = 0.79f, stiffness = 520f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** 手风琴面板弹簧（demo-09：stiffness 340 / damping 32 / mass 0.95）。 */
private val AccordionSizeSpring = spring(dampingRatio = 0.89f, stiffness = 358f, visibilityThreshold = IntSize.VisibilityThreshold)
private val AccordionOffsetSpring = spring(dampingRatio = 0.89f, stiffness = 358f, visibilityThreshold = IntOffset.VisibilityThreshold)

/** 箭头旋转。 */
private val ArrowSpring = spring<Float>(dampingRatio = 0.79f, stiffness = 520f)
