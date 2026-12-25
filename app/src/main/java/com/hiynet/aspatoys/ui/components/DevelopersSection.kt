package com.hiynet.aspatoys.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.core.AspatoysProtocol
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 用浏览器或对应的应用打开链接；打不开就复制到剪贴板。 */
@Composable
internal fun rememberUrlOpener(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { url ->
            val target = AspatoysProtocol.withInternalOrigin(url) ?: url
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("URL", target))
                Snackbars.show("没能打开浏览器，链接已复制。")
            }
        }
    }
}

/** 开发者卡片分组（概览页与关于页共用）。 */
@Composable
internal fun DevelopersSection(
    onOpenUrl: (String) -> Unit = rememberUrlOpener(),
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "开发者",
            style = MaterialTheme.typography.labelMedium.onPage(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        ContributorCard("TenkinMori", "https://github.com/TenkinMori", "https://space.bilibili.com/3546911206280055", onOpenUrl)
        ContributorCard("囚魚玖", "https://github.com/Aperfish", "https://space.bilibili.com/354301784", onOpenUrl)
        ContributorCard("企鹅鹅", "https://github.com/higashitaniyume", null, onOpenUrl)
    }
}

/** 开发者卡片：名字和主页按钮，手指划过时有全息高光。 */
@Composable
private fun ContributorCard(name: String, githubUrl: String, bilibiliUrl: String?, onOpenUrl: (String) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().holographicSheen(ToysShape.Large),
        shape = ToysShape.Large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.heightIn(min = 72.dp).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ToysPillButton("GitHub", { onOpenUrl(githubUrl) }, Modifier.semantics { contentDescription = "$name 的 GitHub" })
            if (!bilibiliUrl.isNullOrBlank()) {
                ToysPillButton("B 站", { onOpenUrl(bilibiliUrl) }, Modifier.semantics { contentDescription = "$name 的哔哩哔哩" })
            }
        }
    }
}

/**
 * 开发者卡片的指针 / 触摸全息高光（demo-06）。
 *
 * 触点下方叠一层随手指移动的主题色径向高光与镜面亮点，卡片向触点方向轻微 3D 倾斜，松手弹回。
 * 只在 Initial 阶段旁听指针、不消费事件，卡片里的链接行照常可点、页面照常可滚。
 * 触点只在绘制 / 图层阶段读取，移动时不触发重组（对应原版直接改 CSS 变量的做法）。
 * 系统关闭动画时不倾斜，只保留高光。
 */
@Composable
private fun Modifier.holographicSheen(shape: Shape): Modifier {
    val reducedMotion = rememberReducedMotion()
    val glare = remember { Animatable(0f) }
    val tiltX = remember { Animatable(0f) }
    val tiltY = remember { Animatable(0f) }
    var touch by remember { mutableStateOf(Offset.Unspecified) }
    val tiltTargets = remember { Channel<Pair<Float, Float>?>(Channel.CONFLATED) }
    val glareTargets = remember { Channel<Float>(Channel.CONFLATED) }
    LaunchedEffect(reducedMotion) {
        coroutineScope {
            launch {
                for (goal in glareTargets) {
                    val dur = if (goal > 0f) ToysMotion.Enter else ToysMotion.Enter * 2
                    glare.animateTo(goal, tween(dur))
                }
            }
            launch {
                for (target in tiltTargets) {
                    if (target == null || reducedMotion) {
                        launch { tiltX.animateTo(0f, TiltSpring) }
                        launch { tiltY.animateTo(0f, TiltSpring) }
                    } else {
                        launch { tiltY.animateTo(target.first, TiltSpring) }
                        launch { tiltX.animateTo(target.second, TiltSpring) }
                    }
                }
            }
        }
    }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.surface.luminance() < 0.5f
    val sheenA = scheme.primary.copy(alpha = if (dark) 0.22f else 0.16f)
    val sheenB = scheme.tertiary.copy(alpha = if (dark) 0.14f else 0.10f)
    val specular = Color.White.copy(alpha = if (dark) 0.16f else 0.5f)
    return this
        .pointerInput(reducedMotion) {
            try {
                awaitPointerEventScope {
                    var wasActive = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull()
                        if (change == null) {
                            if (wasActive || glare.targetValue != 0f || tiltX.targetValue != 0f || tiltY.targetValue != 0f) {
                                wasActive = false
                                glareTargets.trySend(0f)
                                tiltTargets.trySend(null)
                            }
                            continue
                        }
                        val mouse = change.type == PointerType.Mouse
                        val active = when (event.type) {
                            PointerEventType.Exit -> false
                            PointerEventType.Release -> mouse
                            else -> change.pressed || mouse
                        }
                        if (active && size.width > 0 && size.height > 0) {
                            touch = change.position
                            val nx = (change.position.x / size.width).coerceIn(0f, 1f) - 0.5f
                            val ny = (change.position.y / size.height).coerceIn(0f, 1f) - 0.5f
                            if (!wasActive || glare.targetValue != 1f) {
                                glareTargets.trySend(1f)
                            }
                            wasActive = true
                            if (!reducedMotion) {
                                tiltTargets.trySend((nx * MaxTiltDegrees * 2) to (-ny * MaxTiltDegrees * 2))
                            }
                        } else if (wasActive || glare.targetValue != 0f || tiltX.targetValue != 0f || tiltY.targetValue != 0f) {
                            wasActive = false
                            glareTargets.trySend(0f)
                            tiltTargets.trySend(null)
                        }
                    }
                }
            } finally {
                glareTargets.trySend(0f)
                tiltTargets.trySend(null)
            }
        }
        .graphicsLayer {
            rotationX = tiltX.value
            rotationY = tiltY.value
            cameraDistance = 14f * density
            this.shape = shape
            clip = true
        }
        .drawWithContent {
            drawContent()
            val strength = glare.value
            val point = touch
            if (strength <= 0f || !point.isSpecified) return@drawWithContent
            val reach = maxOf(size.width, size.height)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(sheenA, sheenB, Color.Transparent),
                    center = point,
                    radius = reach * 0.7f,
                ),
                alpha = strength,
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(specular, Color.Transparent),
                    center = point,
                    radius = reach * 0.22f,
                ),
                alpha = strength,
            )
        }
}

/** 全息卡倾斜跟手与回弹（demo-06 morph 弹簧）。 */
private val TiltSpring = MotionSprings.Morph.spec(0.01f)

/** 全息卡单侧最大倾斜角（度）。 */
private const val MaxTiltDegrees = 4f
