package com.hiynet.aspatoys.ui.theme

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundImages

/** Desktop motion.css timing. Compose animations still honor the system animator scale. */
object ToysMotion {
    const val Fast = 120
    const val Enter = 220
    const val Exit = 140
    val Easing = CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)
}

/** A static, GPU-blurred image: scrolling and tab changes never restart a background animation. */
@Composable
fun ToysBackdrop(settings: AppSettings, modifier: Modifier = Modifier) {
    val imageName by rememberBackgroundImage(settings)
    val context = LocalContext.current
    val images = remember(context, settings) { BackgroundImages(context, settings) }
    val customImage by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, imageName) {
        value = runCatching { images.load(imageName)?.asImageBitmap() }.getOrNull()
    }
    val base = MaterialTheme.colorScheme.background
    val dark = base.luminance() < 0.5f

    Box(modifier = modifier.fillMaxSize().background(base)) {
        val imported = customImage
        if (imported != null && imageName.isNotEmpty()) {
            val supportsGpuBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val imageModifier = if (supportsGpuBlur) {
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { scaleX = 1.12f; scaleY = 1.12f }
                    .blur(24.dp, edgeTreatment = BlurredEdgeTreatment.Unbounded)
            } else {
                Modifier.fillMaxSize()
            }
            Image(
                bitmap = imported,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = imageModifier,
            )
            // Android 9–11 上 Modifier.blur 不生效，提高前景渐变遮罩不透明度以保证文字可读性。
            val gradientStops = when {
                dark && supportsGpuBlur -> listOf(base.copy(alpha = 0.50f), base.copy(alpha = 0.72f), base.copy(alpha = 0.94f))
                dark -> listOf(base.copy(alpha = 0.72f), base.copy(alpha = 0.84f), base.copy(alpha = 0.96f))
                supportsGpuBlur -> listOf(base.copy(alpha = 0.83f), base.copy(alpha = 0.90f), base.copy(alpha = 0.97f))
                else -> listOf(base.copy(alpha = 0.90f), base.copy(alpha = 0.94f), base.copy(alpha = 0.98f))
            }
            Box(
                Modifier.fillMaxSize().background(Brush.verticalGradient(gradientStops)),
            )
        }
    }
}

/** Cosmetic only: leaves click handling, hit targets and accessibility semantics with the caller. */
@Composable
fun Modifier.toysPressFeedback(interactionSource: MutableInteractionSource): Modifier {
    if (rememberReducedMotion()) return this
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.97f else 1f,
        animationSpec = tween(ToysMotion.Fast, easing = ToysMotion.Easing),
        label = "toys-press",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** 分组面板：没有描边，靠 [layered] 换过的底色和页面分开。单独成块的列表项传 [ToysShape.Medium]。 */
@Composable
fun Modifier.toysPanel(shape: Shape = ToysShape.Large): Modifier = this
    .clip(shape)
    .background(MaterialTheme.colorScheme.surfaceContainerLow)

/** 面板里再分一层时用的浅灰底；面板里不要再套一个 [toysPanel]，两层同色会糊在一起。 */
@Composable
fun Modifier.toysInset(shape: Shape = ToysShape.Medium): Modifier = this
    .clip(shape)
    .background(MaterialTheme.colorScheme.rowHighlight)

/** 选中项的主题色描边。没选中时什么都不画，和 [toysPanel] 的形状保持一致。 */
@Composable
fun Modifier.toysSelected(selected: Boolean, shape: Shape = ToysShape.Large): Modifier =
    if (selected) border(2.dp, MaterialTheme.colorScheme.primary, shape) else this

/** 一级页面标题。[subtitle] 只写这一页必须先知道的事，没有就不传。 */
@Composable
fun ToysPageHeading(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    target: (@Composable () -> Unit)? = null,
) {
    Column(modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        target?.invoke()
    }
}

/** 带标题的内容面板，放表单、说明这类不成行的内容；成行的内容用 `ToysGroup`。 */
@Composable
fun ToysSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().toysPanel().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}
