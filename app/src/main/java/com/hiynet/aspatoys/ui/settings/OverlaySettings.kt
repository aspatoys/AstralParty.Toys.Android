package com.hiynet.aspatoys.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysFloatingBar
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysIconButton
import com.hiynet.aspatoys.ui.components.ToysMenu
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysMenuRow
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSliderRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.UnsavedChangesDialog
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 游戏内悬浮窗的大小、闲置效果和模组分组。
 *
 * 滑杆和分组改的都是草稿，点浮出来的「保存」才写进游戏；没保存就返回时先问一句。
 */
@Composable
internal fun OverlaySettings(settings: AppSettings, bottomInset: Dp, onBack: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val store = remember { OverlayOptionsStore(context) }
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    var value by remember { mutableStateOf(OverlayOptions()) }
    /** 上次读到或保存的内容，和 [value] 不一样就是有未保存的更改；还没读到时为 null。 */
    var saved by remember { mutableStateOf<OverlayOptions?>(null) }
    var busy by remember { mutableStateOf(true) }
    var asking by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var assignOpen by rememberSaveable { mutableStateOf(false) }
    var mods by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    // 分组本身没有 id：界面另配一列稳定 key，跟着上移 / 下移 / 删除同步变动，重排动画才能认出“谁是谁”。
    var keySeed by remember { mutableLongStateOf(0L) }
    var groupKeys by remember { mutableStateOf(emptyList<Long>()) }
    /** 展开中的分组（手风琴，一次只开一个）。 */
    var expandedKey by remember { mutableStateOf<Long?>(null) }
    /** 截止到这个时刻前发生的位置变化才做重排动画；展开收起等引起的位移直接落位。 */
    var reorderArmedUntil by remember { mutableLongStateOf(0L) }
    val root = settings.loaderRootPath
    val dirty = saved?.let { it != value.normalized() } == true

    fun freshKeys(count: Int): List<Long> = List(count) { keySeed + it }.also { keySeed += count }

    /** 整体替换分组（读取 / 保存回读）：数量变了就重新配 key。 */
    fun adopt(next: OverlayOptions) {
        if (next.groups.size != groupKeys.size) {
            groupKeys = freshKeys(next.groups.size)
            expandedKey = null
        }
        value = next
        saved = next.normalized()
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
            adopt(withContext(Dispatchers.IO) { store.read(root) })
            mods = withContext(Dispatchers.IO) {
                AppContainer(context).loader.scan().entries.map { it.id to it.shownName }
                    .filter { it.first != "SpeedHackMod" }.distinctBy { it.first }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            // 读不到也能改：从默认值开始，保存时只写改动过的几项。
            if (saved == null) adopt(value)
            Snackbars.show(error.message ?: "读取失败。")
        } finally { busy = false }
    }
    LaunchedEffect(root) { load() }

    fun save(then: () -> Unit = {}) {
        if (busy) return
        busy = true
        val snapshot = value.normalized()
        scope.launch {
            try {
                val (synced, current) = withContext(Dispatchers.IO) { store.save(root, snapshot) to store.read(root) }
                adopt(current)
                Snackbars.show(
                    if (synced) "已同步到游戏，大约一秒后生效。"
                    else "已保存。连上 Shizuku 或 Root 后重新打开应用，会自动同步到游戏。",
                )
                then()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                saved = snapshot
                Snackbars.show("已保存，但没能同步到游戏：${error.message}。连上后会重试。")
                then()
            } finally { busy = false }
        }
    }

    val leave: () -> Unit = { if (dirty) asking = true else onBack() }
    BackHandler(enabled = dirty) { asking = true }

    Box(Modifier.fillMaxSize()) {
        ToysPage(bottomInset, extraBottom = if (dirty) 84.dp else 20.dp) {
            ToysTopBar("游戏内悬浮窗", onBack = leave) {
                var open by remember { mutableStateOf(false) }
                Box {
                    ToysIconButton(R.drawable.ic_more, "更多操作", { open = true }, Modifier.offset(x = 12.dp))
                    ToysMenu(
                        open, { open = false },
                        listOf(
                            ToysMenuItem("恢复默认大小", enabled = !busy) { value = value.copy(width = 1f, height = 1f, fontScale = 1f) },
                            ToysMenuItem("重新读取", enabled = !busy) { scope.launch { load() } },
                        ),
                        alignEnd = true,
                    )
                }
            }

            OverlayPreview(value)

            ToysGroup {
                ToysSliderRow(
                    "窗口大小", value.width, percent(value.width), 0.65f..1.6f,
                    { value = value.copy(width = it, height = it) }, enabled = !busy,
                )
                ToysSliderRow(
                    "文字大小", value.fontScale, percent(value.fontScale), 0.8f..1.4f,
                    { value = value.copy(fontScale = it) }, enabled = !busy,
                )
            }

            ToysGroup {
                val idle = value.idleSeconds > 0f
                ToysSliderRow(
                    "闲置多久变淡", value.idleSeconds, if (idle) "${value.idleSeconds.toInt()} 秒" else "不变淡", 0f..15f,
                    { value = value.copy(idleSeconds = it.roundToInt().toFloat()) }, enabled = !busy,
                )
                MotionExpandable(idle) {
                    ToysSliderRow(
                        "变淡后的浓度", value.idleOpacity, percent(value.idleOpacity), 0.15f..1f,
                        { value = value.copy(idleOpacity = it) }, enabled = !busy,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "模组分组，对应悬浮窗里的「模组配置」页",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                value.groups.forEachIndexed { index, group ->
                    val groupKey = groupKeys.getOrNull(index) ?: (-1L - index)
                    key(groupKey) {
                        OverlayGroupCard(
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
                val available = remember(mods, value.groups) {
                    (mods + value.groups.flatMap { group -> group.mods.map { it to it } }).distinctBy { it.first }.sortedBy { it.second }
                }
                ToysGroup {
                    ToysRow(
                        "添加分组",
                        value = "${value.groups.size}/$MaxGroups",
                        enabled = !busy && value.groups.size < MaxGroups,
                        onClick = { adding = true },
                    )
                    if (available.isNotEmpty()) ToysExpandableRow(
                        "给模组选分组", assignOpen, { assignOpen = it },
                        subtitle = "没选的归到「其他」",
                        value = "已选 ${value.groups.sumOf { it.mods.size }} 个",
                    ) {
                        available.forEach { (id, name) ->
                            val assigned = value.groups.indexOfFirst { id in it.mods }
                            ToysMenuRow(
                                title = name,
                                key = "mod:$id",
                                value = value.groups.getOrNull(assigned)?.name ?: "其他",
                                enabled = !busy,
                                items = (listOf(-1) + value.groups.indices).map { target ->
                                    ToysMenuItem(value.groups.getOrNull(target)?.name ?: "其他", selected = target == assigned) {
                                        value = value.copy(groups = value.groups.mapIndexed { i, group ->
                                            group.copy(mods = group.mods.filterNot { it == id } + if (i == target) listOf(id) else emptyList())
                                        })
                                    }
                                },
                            )
                        }
                    }
                }
            }

            Text(
                "透明度在游戏里调：打开悬浮窗侧栏的「设置」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }
        ToysFloatingBar(
            visible = dirty,
            text = "有未保存的更改",
            actionLabel = if (busy) "保存中…" else "保存",
            enabled = !busy,
            onAction = { save() },
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset),
        )
    }

    if (adding) AddGroupDialog(
        onAdd = { name ->
            adding = false
            groupKeys = groupKeys + freshKeys(1)
            value = value.copy(groups = value.groups + OverlayGroup(name))
        },
        onDismiss = { adding = false },
    )
    if (asking) UnsavedChangesDialog(
        onSave = { asking = false; save(then = onBack) },
        onDiscard = { asking = false; saved?.let { value = it }; onBack() },
        onKeepEditing = { asking = false },
    )
}

private fun percent(value: Float): String = "${(value * 100).roundToInt()}%"

@Composable
private fun AddGroupDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加分组") },
        text = {
            OutlinedTextField(name, { name = it.take(30) }, label = { Text("分组名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        },
        confirmButton = { TextButton(onClick = { onAdd(name.trim()) }, enabled = name.isNotBlank()) { Text("添加") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 用固定画布预览滑杆草稿，避免拖动时改变下方滑杆位置或写入游戏。 */
@Composable
private fun OverlayPreview(options: OverlayOptions) {
    val scheme = MaterialTheme.colorScheme
    val idle = options.idleSeconds > 0f
    val opacity = if (idle) options.idleOpacity else 1f
    Column(
        Modifier.fillMaxWidth().toysPanel().padding(16.dp),
    ) {
        Text(if (idle) "预览，闲置后的样子" else "预览", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
        Box(Modifier.fillMaxWidth().height(108.dp), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.width(168.dp * options.width).height(60.dp * options.height).alpha(opacity),
                shape = ToysShape.Small,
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
        targetValue = if (expanded) scheme.secondaryContainer else scheme.surfaceContainerLow,
        animationSpec = tween(ToysMotion.Enter),
        label = "group-container",
    )
    val shape = ToysShape.Medium
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = container,
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .clickable(onClickLabel = if (expanded) "收起分组" else "展开分组", onClick = onToggle)
                    .heightIn(min = 58.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        group.name.ifBlank { "未命名分组" },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    "${group.mods.size} 个模组",
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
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
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        group.name,
                        onRename,
                        enabled = !busy,
                        label = { Text("分组名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToysPillButton("上移", onMoveUp, enabled = !busy && canMoveUp, tonal = false)
                        ToysPillButton("下移", onMoveDown, enabled = !busy && canMoveDown, tonal = false)
                        Spacer(Modifier.weight(1f))
                        TextButton(onDelete, enabled = !busy, colors = ButtonDefaults.textButtonColors(contentColor = scheme.error)) { Text("删除") }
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

/** 悬浮窗里最多显示的分组数。 */
private const val MaxGroups = 8

/** 重排动画的有效窗口（毫秒）。 */
private const val ReorderArmMillis = 450L

/** 重排弹簧（demo-11：520 / 36）。 */
private val ReorderSpring = MotionSprings.Spec520x36.spec(IntOffset.VisibilityThreshold)
