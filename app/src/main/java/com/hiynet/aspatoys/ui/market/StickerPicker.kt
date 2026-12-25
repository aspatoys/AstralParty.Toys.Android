package com.hiynet.aspatoys.ui.market

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.market.Sticker
import com.hiynet.aspatoys.data.market.StickerCatalog
import com.hiynet.aspatoys.data.market.StickerCategory
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.market.filter
import com.hiynet.aspatoys.ui.components.ToysBottomSheet
import com.hiynet.aspatoys.ui.components.ToysIconButton
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.motionSpec
import com.hiynet.aspatoys.ui.theme.ToysFloating
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysInset
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import kotlinx.coroutines.launch

/** 选贴纸的底部面板。点一下就贴上并关闭；长按看大图和收藏。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerPicker(stickers: StickerController, target: StickerTarget) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ToysBottomSheet(onDismissRequest = stickers::closePicker, sheetState = sheet) {
        StickerPickerContent(
            stickers = stickers,
            target = target,
            onPick = { sticker ->
                stickers.press(target, sticker.id, sticker.imageUrl)
                scope.launch { sheet.hide() }.invokeOnCompletion { stickers.closePicker() }
            },
            // 高度固定，换分类、搜索时面板不会忽高忽低；键盘弹出时面板自己会让开，网格跟着变矮。
            modifier = Modifier.fillMaxHeight(0.88f),
        )
    }
}

@Composable
internal fun StickerPickerContent(
    stickers: StickerController,
    target: StickerTarget,
    onPick: (Sticker) -> Unit,
    modifier: Modifier = Modifier,
    initialCategory: StickerCategory = StickerCategory.All,
    initialSearch: String = "",
) {
    var search by remember { mutableStateOf(initialSearch) }
    var category by remember { mutableStateOf(initialCategory) }
    var preview by remember { mutableStateOf<Sticker?>(null) }
    val catalog = stickers.catalog
    val searching = search.isNotBlank()
    val shown = remember(catalog, category, search, stickers.recent, stickers.favorites) {
        catalog?.filter(category, search, stickers.recent, stickers.favorites).orEmpty()
    }

    Column(modifier.fillMaxWidth()) {
        PickerSearch(search) { search = it }
        if (catalog != null) {
            CategoryTabs(stickers, catalog, category.takeUnless { searching }) {
                category = it
                search = ""
            }
        }
        if (!stickers.hintSeen && catalog != null) {
            Row(
                Modifier.padding(horizontal = 20.dp).padding(top = 8.dp).fillMaxWidth().toysInset(ToysShape.Small).padding(start = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("长按贴纸可以看大图、加收藏。", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                ToysPillButton("知道了", stickers::dismissHint, tonal = false)
            }
        }
        if (stickers.catalogError != null && catalog != null) {
            Text(
                "现在连不上市场，显示的是上次存下的贴纸。",
                Modifier.padding(horizontal = 20.dp).padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            catalog == null && stickers.catalogError == null -> Hint("正在读取贴纸…", loading = true)
            catalog == null -> Hint(stickers.catalogError.orEmpty(), action = "重试") { stickers.loadCatalog(retry = true) }
            else -> {
                Text(
                    if (searching) "找到 ${shown.size} 张" else categoryName(catalog, category),
                    Modifier.padding(horizontal = 20.dp).padding(top = 12.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    shown.isNotEmpty() -> StickerGrid(
                        stickers = stickers,
                        target = target,
                        items = shown,
                        onPick = onPick,
                        onPreview = {
                            stickers.dismissHint()
                            preview = it
                        },
                    )
                    searching -> Hint("没有找到「${search.trim()}」。试试角色名，或者搜「动图」。")
                    category == StickerCategory.Favorites -> Hint("还没有收藏。长按一张贴纸就能收藏。")
                    category == StickerCategory.Recent -> Hint("还没有用过贴纸。贴过的会出现在这里。")
                    else -> Hint("这一组还没有贴纸。")
                }
            }
        }
    }

    preview?.let { sticker ->
        StickerPreview(
            stickers = stickers,
            sticker = sticker,
            mine = stickers.state(target)?.mine(sticker.id) == true,
            onPick = {
                preview = null
                onPick(sticker)
            },
            onDismiss = { preview = null },
        )
    }
}

private fun categoryName(catalog: StickerCatalog, category: StickerCategory): String = when (category) {
    StickerCategory.Recent -> "最近使用"
    StickerCategory.Favorites -> "收藏"
    StickerCategory.All -> "全部"
    is StickerCategory.Group -> catalog.groups.firstOrNull { it.id == category.id }?.name ?: category.id
}

@Composable
private fun PickerSearch(value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        singleLine = true,
        shape = ToysShape.Medium,
        placeholder = { Text("角色名、动图或静态") },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (value.isEmpty()) null else ({ ToysIconButton(R.drawable.ic_close, "清空搜索", { onChange("") }) }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
    )
}

// ============================== 分类 ==============================

private val TabSize = 48.dp
private val TabGap = 4.dp

/**
 * 横向滚动的分类。选中底板用弹簧滑到新分类（demo-05）。
 *
 * 分类有四十个，只组合看得见的，缩略图才不会一次全下载；底板因此不能靠子项登记位置，
 * 而是在绘制时按下标和滚动位置算，滚动时也不会慢一帧。
 */
@Composable
private fun CategoryTabs(
    stickers: StickerController,
    catalog: StickerCatalog,
    selected: StickerCategory?,
    onSelect: (StickerCategory) -> Unit,
) {
    val tabs = remember(catalog) {
        listOf(StickerCategory.Recent, StickerCategory.Favorites, StickerCategory.All) + catalog.groups.map { StickerCategory.Group(it.id) }
    }
    val state = rememberLazyListState()
    val index = tabs.indexOf(selected)
    var lastIndex by remember { mutableStateOf(index.coerceAtLeast(0)) }
    LaunchedEffect(index) { if (index >= 0) lastIndex = index }
    val position by animateFloatAsState((if (index >= 0) index else lastIndex).toFloat(), motionSpec(MotionSprings.Snappy), label = "sticker-tab")
    val alpha by animateFloatAsState(if (index >= 0) 1f else 0f, label = "sticker-tab-alpha")
    val color = MaterialTheme.colorScheme.secondaryContainer
    LazyRow(
        state = state,
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(TabGap),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clipToBounds()
            .drawBehind {
                val layout = state.layoutInfo
                val first = layout.visibleItemsInfo.firstOrNull() ?: return@drawBehind
                val stride = (TabSize + TabGap).toPx()
                val x = first.offset - layout.viewportStartOffset + (position - first.index) * stride
                drawRoundRect(color, Offset(x, 0f), Size(TabSize.toPx(), size.height), CornerRadius(16.dp.toPx()), alpha = alpha)
            }
            .selectableGroup(),
    ) {
        itemsIndexed(tabs, key = { _, tab -> (tab as? StickerCategory.Group)?.id?.let { "group:$it" } ?: tab.toString() }) { _, tab ->
            Box(
                Modifier
                    .size(TabSize)
                    .clip(ToysShape.Medium)
                    .selectable(tab == selected, role = Role.Tab) { onSelect(tab) }
                    .semantics { contentDescription = categoryName(catalog, tab) },
                contentAlignment = Alignment.Center,
            ) {
                val icon = when (tab) {
                    StickerCategory.Recent -> R.drawable.ic_sticker_recent
                    StickerCategory.Favorites -> R.drawable.ic_sticker_star
                    StickerCategory.All -> R.drawable.ic_sticker_all
                    is StickerCategory.Group -> null
                }
                if (icon != null) {
                    Icon(
                        painterResource(icon),
                        contentDescription = null,
                        tint = if (tab == selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                } else {
                    val group = catalog.groups.first { it.id == (tab as StickerCategory.Group).id }
                    StickerImage(stickers, group.thumbUrl, Modifier.size(34.dp))
                }
            }
        }
    }
}

// ============================== 网格 ==============================

@Composable
private fun StickerGrid(
    stickers: StickerController,
    target: StickerTarget,
    items: List<Sticker>,
    onPick: (Sticker) -> Unit,
    onPreview: (Sticker) -> Unit,
) {
    val state = stickers.state(target)
    val grid = rememberLazyGridState()
    LaunchedEffect(items) { grid.scrollToItem(0) }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(60.dp),
        state = grid,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(items, key = { it.id }) { sticker ->
            StickerCell(
                stickers = stickers,
                sticker = sticker,
                mine = state?.mine(sticker.id) == true,
                favorite = sticker.id in stickers.favorites,
                onPick = { onPick(sticker) },
                onPreview = { onPreview(sticker) },
            )
        }
    }
}

@Composable
private fun StickerCell(
    stickers: StickerController,
    sticker: Sticker,
    mine: Boolean,
    favorite: Boolean,
    onPick: () -> Unit,
    onPreview: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    Box(
        Modifier
            .aspectRatio(1f)
            .toysPressFeedback(interactions)
            .clip(ToysShape.Medium)
            .background(if (mine) scheme.primaryContainer else scheme.surfaceContainerLow)
            .combinedClickable(
                interactionSource = interactions,
                indication = null,
                role = Role.Button,
                onClickLabel = if (mine) "取消回应" else "贴上",
                onLongClickLabel = "看大图",
                onLongClick = onPreview,
                onClick = onPick,
            )
            .semantics {
                contentDescription = "${sticker.groupName} 的${if (sticker.animated) "动图" else "贴纸"}"
                stateDescription = listOfNotNull("已回应".takeIf { mine }, "已收藏".takeIf { favorite }).joinToString("，")
            },
        contentAlignment = Alignment.Center,
    ) {
        StickerImage(stickers, sticker.imageUrl, Modifier.size(46.dp), animate = sticker.animated)
        if (mine) {
            Box(
                Modifier.align(Alignment.TopEnd).offset((-3).dp, 3.dp).size(16.dp).background(scheme.primary, ToysShape.Full),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = scheme.onPrimary, modifier = Modifier.size(12.dp)) }
        }
        if (favorite) {
            Icon(
                painterResource(R.drawable.ic_sticker_star),
                contentDescription = null,
                tint = scheme.tertiary,
                modifier = Modifier.align(Alignment.BottomEnd).offset((-4).dp, (-4).dp).size(13.dp),
            )
        }
    }
}

/** 长按弹出的大图。 */
@Composable
private fun StickerPreview(stickers: StickerController, sticker: Sticker, mine: Boolean, onPick: () -> Unit, onDismiss: () -> Unit) {
    val favorite = sticker.id in stickers.favorites
    Dialog(onDismissRequest = onDismiss) {
        ToysFloating {
            Surface(shape = ToysShape.Sheet, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.widthIn(max = 320.dp)) {
                StickerPreviewContent(stickers, sticker, favorite, mine, onPick)
            }
        }
    }
}

@Composable
internal fun StickerPreviewContent(stickers: StickerController, sticker: Sticker, favorite: Boolean, mine: Boolean, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(168.dp).toysInset(ToysShape.Large), contentAlignment = Alignment.Center) {
            StickerImage(stickers, sticker.imageUrl, Modifier.size(128.dp), animate = sticker.animated)
        }
        Spacer(Modifier.height(16.dp))
        Text(sticker.groupName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (sticker.animated) "动图" else "静态",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToysPillButton(if (favorite) "取消收藏" else "收藏", { stickers.toggleFavorite(sticker.id) }, tonal = false)
            ToysPillButton(if (mine) "取消回应" else "贴上", onPick)
        }
    }
}

/** 网格里没有东西时的一句话。 */
@Composable
private fun Hint(text: String, loading: Boolean = false, action: String? = null, onAction: () -> Unit = {}) {
    Column(
        Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(horizontal = 32.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.5.dp)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) ToysPillButton(action, onAction)
    }
}
