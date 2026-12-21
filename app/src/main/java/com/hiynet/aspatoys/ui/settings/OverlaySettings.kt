package com.hiynet.aspatoys.ui.settings

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.OverlayGroup
import com.hiynet.aspatoys.data.settings.OverlayOptions
import com.hiynet.aspatoys.data.settings.OverlayOptionsStore
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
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
        OverlayPreview(value)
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
        Text("自定义分组会同步到游戏内「模组配置」页，用于按分类展示模组；未分配的模组归入「其他」。")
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

/** 用固定画布预览滑杆草稿，避免拖动时改变下方滑杆位置或写入游戏。 */
@Composable
private fun OverlayPreview(options: OverlayOptions) {
    val scheme = MaterialTheme.colorScheme
    val idle = options.idleSeconds > 0f
    val opacity = if (idle) options.idleOpacity else 1f
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(scheme.surfaceContainerHigh).padding(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("悬浮窗预览", style = MaterialTheme.typography.labelLarge)
            Text(if (idle) "闲置后" else "常显", style = MaterialTheme.typography.labelMedium, color = scheme.primary)
        }
        Box(Modifier.fillMaxWidth().height(108.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.width(168.dp * options.width).height(60.dp * options.height).alpha(opacity),
                shape = RoundedCornerShape(14.dp),
                color = scheme.primaryContainer,
                contentColor = scheme.onPrimaryContainer,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(8.dp).background(scheme.primary, CircleShape))
                    Text("模组", fontSize = (14f * options.fontScale).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * 一个自定义分组的手风琴卡片（demo-09）。
 *
 * 收起时只显示序号、名称和模组数；点开后用共用的 [MotionExpandable] 以面板弹簧展开高度、正文轻推淡入，
 * 箭头 [rotateOnExpand] 同步旋转。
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
                    // 右箭头先转 90° 朝下表示可展开，展开时再转半圈朝上。
                    modifier = Modifier.size(20.dp).rotate(90f).rotateOnExpand(expanded),
                    tint = scheme.onSurfaceVariant,
                )
            }
            MotionExpandable(expanded = expanded) {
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
    val holder = remember { PlacementHolder() }
    val shift = remember { Animatable(IntOffset.Zero, IntOffset.VectorConverter) }
    var reorderTick by remember { mutableIntStateOf(0) }
    var pendingStart by remember { mutableStateOf<IntOffset?>(null) }

    LaunchedEffect(reorderTick, enabled) {
        if (!enabled) {
            pendingStart = null
            holder.immediate = null
            shift.snapTo(IntOffset.Zero)
            return@LaunchedEffect
        }
        val start = pendingStart ?: return@LaunchedEffect
        shift.snapTo(start)
        holder.immediate = null
        pendingStart = null
        shift.animateTo(IntOffset.Zero, ReorderSpring)
    }

    return this
        .onPlaced { coords ->
            val current = coords.positionInParent().round()
            val last = holder.lastTarget
            holder.lastTarget = current
            if (last != null && last != current && enabled && SystemClock.uptimeMillis() < armedUntil) {
                val start = shift.value + (last - current)
                holder.immediate = start
                pendingStart = start
                reorderTick++
            }
        }
        .offset {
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

/** 重排弹簧（demo-11：520 / 36）。 */
private val ReorderSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
