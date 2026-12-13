package com.hiynet.aspatoys.ui.customize

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import com.hiynet.aspatoys.ui.components.Operations
import com.hiynet.aspatoys.ui.motion.FilmRevealState
import com.hiynet.aspatoys.ui.motion.rememberFilmRevealState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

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
    return rememberFilmRevealState(
        trigger = trigger,
        waitUntil = {
            if (Operations.current != null && !Operations.collapsed) {
                snapshotFlow { Operations.current == null || Operations.collapsed }.first { it }
                delay(140L)
            }
        },
    )
}
