package com.hiynet.aspatoys.ui.motion

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.AstralPartyToysTheme

/**
 * 动效画廊：把 `ui/motion` 里的基础件集中摆在一页，方便在 Android Studio 的 Preview（交互模式）里逐个审阅。
 *
 * 只给 Preview 用，**不挂进 App 导航**。顶部开关通过 [LocalMotionReducedOverride] 模拟系统「移除动画」，
 * 用来检查各组件在减弱动画下是否直接到终态。
 */
@Composable
fun MotionGallery(modifier: Modifier = Modifier) {
    var reduced by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalMotionReducedOverride provides reduced) {
        Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("动效画廊", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Text("ui/motion 基础件一览", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("减弱动画", style = MaterialTheme.typography.labelMedium)
                    Switch(reduced, { reduced = it }, Modifier.padding(start = 8.dp))
                }
                SegmentedSection()
                RollingSection()
                GlidingSection()
                ShakeSection()
                SweepSection()
                FilmSection()
                SwapSection()
            }
        }
    }
}

@Composable
private fun GallerySection(title: String, source: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
private fun SegmentedSection() = GallerySection("滑动胶囊分段器 / 指示器", "demo-03 · 05") {
    var mode by remember { mutableStateOf("Shizuku") }
    SlidingPillSegmentedRow(listOf("Shizuku", "Root"), mode, { mode = it }, Modifier.fillMaxWidth()) { option, sel ->
        Text(option, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal)
    }
    var tab by remember { mutableStateOf("图片") }
    SlidingPillSegmentedRow(listOf("图片", "动画", "文案", "布局"), tab, { tab = it }, Modifier.fillMaxWidth()) { option, _ -> Text(option) }

    // 包住现有 FilterChip 行
    var sort by remember { mutableStateOf("最新") }
    SlidingHighlightBox(
        sort,
        highlight = { SlidingHighlightDefaults.Pill(MaterialTheme.colorScheme.secondaryContainer, FilterChipDefaults.shape, 0.dp, FilterChipDefaults.Height) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("最新", "最多下载", "名称").forEach { s ->
                FilterChip(
                    selected = s == sort, onClick = { sort = s }, label = { Text(s) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color.Transparent),
                    modifier = Modifier.highlightAnchor(s),
                )
            }
        }
    }

    // 下划线指示器
    var lang by remember { mutableStateOf("国服") }
    SlidingHighlightBox(lang, highlight = { SlidingHighlightDefaults.Underline() }) {
        Row {
            listOf("国服", "日服", "国际服").forEach { l ->
                Text(
                    l,
                    Modifier
                        .highlightAnchor(l)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { lang = l }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    color = if (l == lang) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RollingSection() = GallerySection("RollingNumber 里程表数字", "demo-05 · 14") {
    var step by remember { mutableIntStateOf(0) }
    val percents = listOf(0, 7, 42, 99, 100, 63)
    val counts = listOf(3, 9, 10, 12, 8, 120)
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RollingNumber("${percents[step % percents.size]}%", style = MaterialTheme.typography.displaySmall)
        RollingNumber("${counts[step % counts.size]} 个模组", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        RollingNumber("${1.5 + step % 4} MB", style = MaterialTheme.typography.bodyMedium)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { step++ }) { Text("下一个") }
        OutlinedButton(onClick = { if (step > 0) step-- }) { Text("上一个") }
    }
}

@Composable
private fun GlidingSection() = GallerySection("游走高亮底板 + 手风琴", "demo-09") {
    var open by remember { mutableStateOf<String?>("加载器") }
    val items = listOf(
        "加载器" to "检查 Shizuku / Root 权限，安装或更新加载器。",
        "悬浮窗" to "调整游戏内悬浮窗的分组、透明度和位置。\n分组可以上移、下移或删除。",
        "背景" to "导入一张自己的图片作为应用背景。",
    )
    GlidingSurfaceColumn(open) {
        items.forEach { (title, body) ->
            val isOpen = open == title
            Column(
                Modifier
                    .fillMaxWidth()
                    .highlightAnchor(title)
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { open = if (isOpen) null else title }
                    .padding(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    ExpandChevron(Modifier.rotateOnExpand(isOpen))
                }
                MotionExpandable(isOpen) {
                    Text(body, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun ShakeSection() = GallerySection("抖动 + 逐格级联着色", "demo-02") {
    var errors by remember { mutableIntStateOf(0) }
    var verified by remember { mutableStateOf(false) }
    Row(Modifier.shake(errors), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        "204816".forEachIndexed { i, c ->
            val bg by rememberCascadeColor(i, verified, MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.surfaceContainerHigh)
            Box(
                Modifier
                    .cascadePop(i, verified)
                    .size(40.dp)
                    .background(bg, RoundedCornerShape(10.dp))
                    .border(1.dp, if (errors > 0 && !verified) MaterialTheme.colorScheme.error else Color.Transparent, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center,
            ) { Text(c.toString(), style = MaterialTheme.typography.titleMedium) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { verified = false; errors++ }) { Text("错码") }
        OutlinedButton(onClick = { verified = !verified }) { Text(if (verified) "重置" else "正确") }
    }
}

@Composable
private fun SweepSection() = GallerySection("复制扫光", "demo-03") {
    var copies by remember { mutableIntStateOf(0) }
    val shape = RoundedCornerShape(12.dp)
    BlurSwap(copies > 0, Modifier.fillMaxWidth()) { copied ->
        Text(
            if (copied) "[12:00:01] 安装加载器…\n[12:00:03] 校验通过\n[12:00:04] 完成（已复制）" else "[12:00:01] 安装加载器…\n[12:00:03] 校验通过\n[12:00:04] 完成",
            Modifier
                .fillMaxWidth()
                .shimmerSweep(copies, shape = shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, shape)
                .padding(12.dp),
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    TextButton(onClick = { copies++ }) { Text(if (copies > 0) "已复制 · 再扫一次" else "复制日志") }
}

@Composable
private fun FilmSection() = GallerySection("灰度 → 彩色显影", "demo-07") {
    var imports by remember { mutableIntStateOf(0) }
    val reveal = rememberFilmRevealState(imports)
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(16.dp))
            .filmReveal({ reveal.progress }, colors.primary)
            .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary, colors.secondary))),
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(onClick = { imports++ }, enabled = !reveal.isRevealing) { Text("导入新图") }
        RollingPercent(reveal.progress, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SwapSection() = GallerySection("BlurSwap 交叉淡入", "demo-03 · 05") {
    var index by remember { mutableIntStateOf(0) }
    val texts = listOf(
        "Shizuku 已授权，可以直接安装。",
        "Root 模式：首次使用需要在授权弹窗里允许。\n安装完成后建议重启游戏。",
        "未检测到游戏。",
    )
    BlurSwap(index % texts.size, Modifier.fillMaxWidth()) { i -> Text(texts[i], style = MaterialTheme.typography.bodyMedium) }
    OutlinedButton(onClick = { index++ }) { Text("切换") }
}

@Preview(name = "动效画廊 · 浅色", showBackground = true, heightDp = 1600)
@Composable
private fun MotionGalleryLightPreview() {
    AstralPartyToysTheme(darkTheme = false, dynamicColor = false) { MotionGallery() }
}

@Preview(name = "动效画廊 · 深色", showBackground = true, heightDp = 1600, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MotionGalleryDarkPreview() {
    AstralPartyToysTheme(darkTheme = true, dynamicColor = false) { MotionGallery() }
}
