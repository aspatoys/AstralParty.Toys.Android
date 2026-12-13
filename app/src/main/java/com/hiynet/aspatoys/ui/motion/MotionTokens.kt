package com.hiynet.aspatoys.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalInspectionMode
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import kotlin.math.sqrt

/*
 * 动效 token：把 Motion Craft Lab 各 demo 的 framer-motion 物理参数翻译成 Compose 预设。
 *
 * 换算：framer-motion 的 spring(stiffness k, damping c, mass m) 是 m·x'' + c·x' + k·x = 0；
 * Compose 的 spring() 固定 mass = 1，只收阻尼比和刚度，所以
 *   dampingRatio = c / (2·√(k·m))
 *   stiffness    = k / m        （保持同样的固有频率 ω₀ = √(k/m)）
 * mass = 1 时 stiffness 原样照抄。
 *
 * 页面里不要直接写 spring(...)/tween(...) 数字，改用这里的预设，并经由 [motionSpec] / [motionTween]
 * 取得 spec——它们在系统「移除动画」时统一返回 snap()。
 */

/**
 * 一组 framer-motion 风格的弹簧参数（k / c / m）。
 *
 * @property stiffness framer 的 stiffness（k）。
 * @property damping framer 的 damping（c）。
 * @property mass framer 的 mass（m），framer 默认 1。
 */
@Immutable
data class MotionSpring(val stiffness: Float, val damping: Float, val mass: Float = 1f) {
    /** Compose 阻尼比：c / (2·√(k·m))。< 1 会回弹。 */
    val dampingRatio: Float get() = damping / (2f * sqrt(stiffness * mass))

    /** Compose 刚度：k / m（Compose 固定 mass = 1）。 */
    val composeStiffness: Float get() = stiffness / mass

    /** 转成 Compose [SpringSpec]（不看减弱动画设置；一般用 [motionSpec]）。 */
    fun <T> spec(visibilityThreshold: T? = null): SpringSpec<T> =
        spring(dampingRatio = dampingRatio, stiffness = composeStiffness, visibilityThreshold = visibilityThreshold)
}

/**
 * 弹簧预设。
 *
 * 分两组：
 * - **原版命名预设**：demo 源码里 `spring('snappy')` 之类实际用到的参数（带 mass），组件默认用这些，手感最贴原版；
 * - **规格标注**：各 demo 规格页「物理参数」一栏写的 `spring(k, c)`（mass = 1），供页面按规格对照选用。
 */
object MotionSprings {
    // ---- 原版命名预设（MotionProvider.spring(name)）----

    /** `snappy` 520/36/m.72（ζ≈0.93）：胶囊滑块、焦点框、箭头旋转这类跟手小件。 */
    val Snappy = MotionSpring(520f, 36f, 0.72f)

    /** `smooth` 420/34/m.8（ζ≈0.93）：容器高度、布局过渡。原版 `spring()` 不传参时的默认值。 */
    val Smooth = MotionSpring(420f, 34f, 0.8f)

    /** `gentle` 340/30/m.82（ζ≈0.90）：慢一点的大块位移。 */
    val Gentle = MotionSpring(340f, 30f, 0.82f)

    /** `bouncy` 460/24/m.75（ζ≈0.65）：有明显回弹的态变胶囊（demo-02 Verified）。 */
    val Bouncy = MotionSpring(460f, 24f, 0.75f)

    /** `morph` 440/35/m.78（ζ≈0.95）：形变 / 共享元素 / 路线条（demo-05/06/13）。 */
    val Morph = MotionSpring(440f, 35f, 0.78f)

    /** RollingNumber 每一位的滚动：500/36/m.72（ζ≈0.98）。 */
    val Digit = MotionSpring(500f, 36f, 0.72f)

    /** demo-09 游走高亮底板与手风琴展开：340/32/m.95（ζ≈0.94）。 */
    val Surface = MotionSpring(340f, 32f, 0.95f)

    /** demo-14 明文卡片原地收敛成列表行：350/30/m.95（ζ≈0.82）。 */
    val CardMorph = MotionSpring(350f, 30f, 0.95f)

    /** demo-01 进度环单段填充：300/28（ζ≈0.81）。 */
    val RingFill = MotionSpring(300f, 28f)

    // ---- 规格页标注的 spring(k, c)，mass = 1 ----

    /** demo-01 分段进度环：350/32（ζ≈0.86）。 */
    val Spec350x32 = MotionSpring(350f, 32f)

    /** demo-04 撤销条 / demo-14 卡片：360/30（ζ≈0.79）。 */
    val Spec360x30 = MotionSpring(360f, 30f)

    /** demo-10 状态徽章：380/32（ζ≈0.82）。 */
    val Spec380x32 = MotionSpring(380f, 32f)

    /** demo-03/05 标签与分段器：420/34（ζ≈0.83）。 */
    val Spec420x34 = MotionSpring(420f, 34f)

    /** demo-06/16 共享元素 / FLIP：440/35（ζ≈0.83）。 */
    val Spec440x35 = MotionSpring(440f, 35f)

    /** demo-02 验证码焦点框：460/34（ζ≈0.79）。 */
    val Spec460x34 = MotionSpring(460f, 34f)

    /** demo-11/12 分组展开、锚定浮层：520/36（ζ≈0.79）。 */
    val Spec520x36 = MotionSpring(520f, 36f)

    /** demo-09 底板（规格原文，同 [Surface]）：340/32/m.95。 */
    val Spec340x32m95 = Surface
}

/** 缓动曲线（CSS cubic-bezier 原样照抄）。 */
object MotionEasing {
    /** 原版 `ease()` 默认曲线 cubic-bezier(0.22, 1, 0.36, 1)：快出慢收，几乎所有位移淡入都用它。 */
    val Standard: Easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    /** demo-01 粒子弧线 cubic-bezier(0.22, 0.8, 0.32, 1)：比 [Standard] 起步略缓。 */
    val Arc: Easing = CubicBezierEasing(0.22f, 0.8f, 0.32f, 1f)

    /** CSS `ease-in-out` cubic-bezier(0.42, 0, 0.58, 1)：demo-02 抖动每段用它。 */
    val InOut: Easing = CubicBezierEasing(0.42f, 0f, 0.58f, 1f)
}

/** 时长（毫秒），对应原版 `ease(秒)` / `scaleDuration(秒)` 里的数字。 */
object MotionDurations {
    /** 内容交叉切换（demo-05 BlurSwap `ease(.15)`）。 */
    const val Swap = 150

    /** 代码块 / 正文位移淡入（demo-03/09 `ease(.16)`）。 */
    const val Fade = 160

    /** 一般淡入（`ease(.18)`）。 */
    const val Enter = 180

    /** demo-02 抖动总时长 0.42s。 */
    const val Shake = 420

    /** demo-02 逐格级联间隔 40ms/项。 */
    const val CascadeStagger = 40

    /** demo-02 每格泛色 + 弹一下的时长 0.24s。 */
    const val CascadeItem = 240

    /** demo-03 复制扫光 0.75s。 */
    const val Sweep = 750

    /** demo-07 胶片显影 0→100% 总时长（按原版 42%/s 加首尾减速估算 ≈2.5s）。 */
    const val FilmReveal = 2490
}

/**
 * 强制覆盖「减弱动画」判断：`null`（默认）跟随系统；`true` / `false` 强制。
 *
 * 只给 Preview / 动效画廊对比两种状态用，页面里不要提供它。
 */
val LocalMotionReducedOverride: ProvidableCompositionLocal<Boolean?> = staticCompositionLocalOf { null }

/**
 * 动效基础件统一使用的「减弱动画」开关：默认就是 [rememberReducedMotion]，
 * 另外允许 [LocalMotionReducedOverride] 覆盖；Preview（layoutlib）里默认不减弱。
 */
@Composable
fun rememberMotionReduced(): Boolean {
    LocalMotionReducedOverride.current?.let { return it }
    if (LocalInspectionMode.current) return false
    return rememberReducedMotion()
}

/** 按预设取弹簧 spec；减弱动画时返回 snap()（直接到终态）。 */
@Composable
fun <T> motionSpec(spring: MotionSpring, visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    if (rememberMotionReduced()) snap() else spring.spec(visibilityThreshold)

/** 按时长 / 曲线取 tween spec；减弱动画时返回 snap()。 */
@Composable
fun <T> motionTween(
    durationMillis: Int,
    easing: Easing = MotionEasing.Standard,
    delayMillis: Int = 0,
): FiniteAnimationSpec<T> =
    if (rememberMotionReduced()) snap() else tween(durationMillis, delayMillis, easing)

/** 非 Composable 场景（已拿到 reduced 值）下的同等入口。 */
fun <T> MotionSpring.specOrSnap(reduced: Boolean, visibilityThreshold: T? = null): FiniteAnimationSpec<T> =
    if (reduced) snap() else spec(visibilityThreshold)
