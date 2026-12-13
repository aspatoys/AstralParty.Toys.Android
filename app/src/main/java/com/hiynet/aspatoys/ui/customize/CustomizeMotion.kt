package com.hiynet.aspatoys.ui.customize

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.FilmRevealState
import com.hiynet.aspatoys.ui.motion.MotionDurations
import com.hiynet.aspatoys.ui.motion.MotionEasing
import com.hiynet.aspatoys.ui.motion.rememberFilmRevealState

/*
 * 定制页专用的两处小动效（不进公共动效库）：
 * - 切换页签时，新页面正文的「模糊位移淡入」；页签行本身不参与，胶囊照常滑移；
 * - 预览图「换图后才显影」的触发判断（显影本身用公共库的 filmReveal）。
 */

/** 切页入场进度（0 → 1）。页面第一次出现或减弱动画时恒为 1。 */
internal val LocalCustomizeSwap = compositionLocalOf<Animatable<Float, *>?> { null }

/**
 * 记住切页入场进度：[tab] 变化的那一帧就从 0 开始（新页面第一帧不会先闪出终态），再缓动到 1。
 * 首次组合直接是 1。
 */
@Composable
internal fun rememberCustomizeSwap(tab: CustomizeTab): Animatable<Float, *> {
    val reduced = rememberReducedMotion()
    var initial by remember { mutableStateOf(true) }
    val progress = remember(tab) { Animatable(if (initial || reduced) 1f else 0f) }
    LaunchedEffect(progress) {
        initial = false
        progress.animateTo(1f, tween(SwapMillis, easing = MotionEasing.Standard))
    }
    return progress
}

/**
 * 页面正文的切页入场（demo-05 BlurSwap 的整页版）：自下方 8dp 上移、淡入、0.985 → 1 缩放，
 * 过渡前半段带一点模糊（Android 12 起，低版本只位移淡入）。进度在绘制层读取，推进时不重组。
 *
 * 只挂在页签行以下的正文上——页签行要保持清晰，胶囊才看得出是在滑。
 */
@Composable
internal fun Modifier.customizeSwapIn(): Modifier {
    val swap = LocalCustomizeSwap.current ?: return this
    return graphicsLayer {
        val p = swap.value
        if (p >= 1f) return@graphicsLayer
        alpha = p
        translationY = (1f - p) * 8.dp.toPx()
        val scale = 0.985f + 0.015f * p
        scaleX = scale; scaleY = scale
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val radius = (1f - p) * 4.dp.toPx()
            renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Decal) else null
        }
    }
}

/**
 * 定制页各子页面的主列表：和 [LazyColumn] 一样，只是跳过开头 [skip] 个条目（页头、页签行）后，
 * 其余条目都包一层 [customizeSwapIn]，切页时正文整体模糊位移淡入、页签行保持不动。
 */
@Composable
internal fun CustomizeLazyColumn(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    skip: Int = 2,
    content: LazyListScope.() -> Unit,
) {
    LazyColumn(modifier, contentPadding = contentPadding, verticalArrangement = verticalArrangement) {
        SwapInScope(this, skip).content()
    }
}

/** 把条目内容包进 [customizeSwapIn] 的 [LazyListScope] 代理；前 [skip] 次声明原样透传。 */
private class SwapInScope(private val base: LazyListScope, private var skip: Int) : LazyListScope by base {
    private fun passThrough(): Boolean = if (skip > 0) { skip--; true } else false

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        if (passThrough()) return base.item(key, contentType, content)
        base.item(key, contentType) { val scope = this; Box(Modifier.customizeSwapIn()) { scope.content() } }
    }

    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) {
        if (passThrough()) return base.items(count, key, contentType, itemContent)
        base.items(count, key, contentType) { index -> val scope = this; Box(Modifier.customizeSwapIn()) { scope.itemContent(index) } }
    }
}

private const val SwapMillis = MotionDurations.Swap + 90

/** 记录一个预览位「最初那张图」。只在组合期间读写，不需要触发重组。 */
private class RevealMemory {
    var decided = false
    var first: Any? = null
}

/**
 * 换图显影（demo-07）的触发判断：同一个预览位最初显示的图保持彩色，之后换成别的图才自下而上显影。
 *
 * @param requested 现在要显示的图的 key（没有图时为 null）。
 * @param shown 已经解码好、正显示的图的 key；还在加载或解码失败时为 null。
 * @param armed 预览位本身是「导入后才出现」的（比如主页背景从视频换成图片）：为 true 时最初那张也显影。
 * @param onArmedUsed armed 已经用掉（开始显影）时回调，调用方据此清掉标记，免得滚出屏幕再滚回来又显影一次。
 */
@Composable
internal fun rememberReplaceReveal(
    requested: Any?,
    shown: Any?,
    armed: Boolean = false,
    onArmedUsed: () -> Unit = {},
): FilmRevealState {
    val memory = remember { RevealMemory() }
    // 「最初」以第一次加载完成为准：原本就没有图（requested == null）也算一种最初。
    if (!memory.decided && (requested == null || shown == requested)) {
        memory.decided = true
        memory.first = if (armed) null else shown
    }
    val trigger = if (memory.decided) shown?.takeIf { it != memory.first } else null
    LaunchedEffect(trigger) { if (trigger != null && armed) onArmedUsed() }
    return rememberFilmRevealState(trigger)
}
