package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * 输入校验失败时的错误态胶囊（demo-02 态变胶囊）。
 *
 * [message] 从 null 变成文字时，胶囊以回弹弹簧从 0.84 放大并撑开高度入场；变回 null 时收缩淡出，
 * 退场期间沿用最后一条文字。减弱动画时直接显隐，颜色文字照常。
 *
 * 错误容器色 +「!」圆点，跟随深浅色主题。模组配置、定制页、设置/加载器页共用这一份。
 */
@Composable
fun ErrorCapsule(message: String?, modifier: Modifier = Modifier) {
    val reduced = rememberMotionReduced()
    var last by remember { mutableStateOf(message.orEmpty()) }
    if (message != null) last = message
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else
            expandVertically(MotionSprings.Smooth.spec(IntSize(1, 1)), expandFrom = Alignment.Top) +
                scaleIn(MotionSprings.Bouncy.spec(), initialScale = 0.84f, transformOrigin = TransformOrigin(0f, 0.5f)) +
                fadeIn(),
        exit = if (reduced) ExitTransition.None else
            shrinkVertically(MotionSprings.Smooth.spec(IntSize(1, 1)), shrinkTowards = Alignment.Top) +
                scaleOut(MotionSprings.Smooth.spec(), targetScale = 0.9f, transformOrigin = TransformOrigin(0f, 0.5f)) +
                fadeOut(),
        label = "error-capsule",
    ) {
        val scheme = MaterialTheme.colorScheme
        Row(
            Modifier
                .padding(top = 6.dp, start = 4.dp)
                .clip(RoundedCornerShape(50))
                .background(scheme.errorContainer)
                .padding(start = 4.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(scheme.error), contentAlignment = Alignment.Center) {
                Text("!", style = MaterialTheme.typography.labelSmall, color = scheme.onError, fontWeight = FontWeight.Bold)
            }
            Text(last, style = MaterialTheme.typography.labelMedium, color = scheme.onErrorContainer)
        }
    }
}

/**
 * 输入框校验外壳（demo-02）：[error] 从无到有时把 [field] 横向阻尼抖动一次，并在下方弹出 [ErrorCapsule]；
 * 错误消失时胶囊收起。只在「无错 → 有错」那一下抖，连续输错不会一直抖。
 *
 * [field] 收到的 Modifier 要原样交给输入框（里面带着抖动与宽度）。
 * 需要「每次提交失败都抖」的场景，直接用 [shake] + [ErrorCapsule] 组合即可。
 */
@Composable
fun ValidatedField(error: String?, modifier: Modifier = Modifier, field: @Composable (Modifier) -> Unit) {
    var shakeTick by remember { mutableIntStateOf(0) }
    var wasError by remember { mutableStateOf(error != null) }
    LaunchedEffect(error != null) {
        if (error != null && !wasError) shakeTick++
        wasError = error != null
    }
    Column(modifier) {
        field(Modifier.fillMaxWidth().shake(shakeTick))
        ErrorCapsule(error)
    }
}
