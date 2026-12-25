package com.hiynet.aspatoys.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.data.settings.BackgroundTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 有背景图时，文字和图标在蒙版上的对比度。用几张极端的图，把每一层按实际叠放的顺序混出来再算。 */
class GlassContrastTest {
    private val images = mapOf(
        "纯白" to intArrayOf(0xFFFFFFFF.toInt()),
        "纯黑" to intArrayOf(0xFF000000.toInt()),
        "黑白花图" to IntArray(100) { if (it / 5 % 2 == 0) 0xFFFFFFFF.toInt() else 0xFF000000.toInt() },
        "鲜红" to intArrayOf(0xFFFF0000.toInt()),
    )

    private fun schemes(): Map<String, ColorScheme> = buildMap {
        put("备用浅色", LightColorScheme.layered())
        put("备用深色", DarkColorScheme.layered())
        PresetColor.entries.forEach { preset ->
            put("${preset.label}浅色", preset.scheme(false).layered())
            put("${preset.label}深色", preset.scheme(true).layered())
        }
    }

    private class Case(val name: String, val glass: Glass, val pixel: Color) {
        val scheme = glass.scheme
        val page = glass.veil.compositeOver(pixel)
        val panel = scheme.surfaceContainerLow.compositeOver(page)
        fun on(layer: Color, base: Color = panel) = layer.compositeOver(base)
    }

    private fun cases(transparencies: List<Int>): List<Case> = schemes().flatMap { (theme, solid) ->
        images.flatMap { (image, pixels) ->
            transparencies.flatMap { t ->
                val glass = glassOf(solid, t, BackgroundTone.of(pixels))
                pixels.distinct().map { Case("$theme／$image／透明度 $t", glass, Color(it)) }
            }
        }
    }

    private val shown = listOf(0, 20, AppSettings.DefaultTransparency, AppSettings.MaxTransparency)

    private fun check(minimum: Float, what: String, pair: (Case) -> Pair<Color, Color>) {
        val worst = cases(shown).map { case -> pair(case).let { (text, back) -> contrast(text, back) } to case.name }.minBy { it.first }
        println("%s：最低 %.2f（%s）".format(what, worst.first, worst.second))
        assertTrue("$what 只有 ${worst.first}，在 ${worst.second}", worst.first >= minimum)
    }

    @Test
    fun `text on panels stays readable over extreme images`() {
        check(4.5f, "面板上的标题") { it.scheme.onSurface to it.panel }
        check(4.5f, "面板上的说明") { it.scheme.onSurfaceVariant to it.panel }
        check(4.5f, "按住的行上的说明") { it.scheme.onSurfaceVariant to it.on(it.scheme.rowHighlight) }
        check(4.5f, "分段器没选中的文字") { it.scheme.onSurfaceVariant to it.on(it.scheme.segmentTrack) }
        check(4.5f, "分段器选中的文字") { it.scheme.onSurface to it.on(it.scheme.segmentPill, it.on(it.scheme.segmentTrack)) }
        check(4.5f, "页面上分段器的文字") { it.scheme.onSurfaceVariant to it.on(it.scheme.onPage(it.scheme.segmentTrack), it.page) }
    }

    @Test
    fun `buttons and tags stay readable`() {
        check(4.5f, "主按钮") { it.scheme.onPrimary to it.scheme.primary }
        check(4.5f, "危险按钮") { it.scheme.onError to it.scheme.error }
        check(4.5f, "次要按钮") { it.scheme.onPrimaryContainer to it.on(it.scheme.primaryContainer) }
        check(4.5f, "标签") { it.scheme.onSecondaryContainer to it.on(it.scheme.secondaryContainer) }
        check(4.5f, "页面上的筛选按钮") { it.scheme.onSecondaryContainer to it.on(it.scheme.secondaryContainer, it.page) }
        check(4.5f, "错误提示条") { it.scheme.onErrorContainer to it.on(it.scheme.errorContainer, it.page) }
    }

    @Test
    fun `icons and accent text reach three to one`() {
        check(3f, "主题色图标") { it.scheme.primary to it.panel }
        check(3f, "错误文字") { it.scheme.error to it.panel }
        check(3f, "第三色图标") { it.scheme.tertiary to it.panel }
        check(3f, "图上的大标题") { it.scheme.onBackground to it.page }
        check(3f, "图上的说明（不算光晕）") { it.scheme.onSurfaceVariant to it.page }
    }

    @Test
    fun `a sheet over the page stays readable`() {
        check(4.5f, "弹出面板的正文") { it.scheme.onSurface to it.on(it.glass.sheet, it.page) }
        check(4.5f, "弹出面板的说明") { it.scheme.onSurfaceVariant to it.on(it.glass.sheet, it.page) }
        check(3f, "弹出面板的链接") { it.scheme.primary to it.on(it.glass.sheet, it.page) }
    }

    @Test
    fun `navigation bar stays readable whatever scrolls under it`() {
        for (under in listOf(Color.White, Color.Black)) check(4.5f, "底栏文字") { case ->
            case.scheme.onSurfaceVariant to case.glass.navigation(case.glass.solid.dock).compositeOver(under)
        }
    }

    @Test
    fun `every step of the transparency slider changes the panels and never the overlays`() {
        val solid = DarkColorScheme.layered()
        val alphas = (0..AppSettings.MaxTransparency).map { glassOf(solid, it, BackgroundTone.Unknown).scheme.surfaceContainerLow.alpha }
        assertTrue(alphas.zipWithNext().all { (a, b) -> b < a })
        assertEquals(1f, alphas.first(), 0.001f)
        assertEquals(solid, glassOf(solid, 60, BackgroundTone.Unknown).solid)
    }

    @Test
    fun `a layer inside a panel stays translucent`() {
        val glass = glassOf(LightColorScheme.layered(), AppSettings.DefaultTransparency, BackgroundTone.of(images.getValue("纯白")))
        val scheme = glass.scheme
        assertTrue(scheme.rowHighlight.compositeOver(scheme.surfaceContainerLow).alpha < 0.8f)
    }

    @Test
    fun `an image that suits the theme gets only the thin veil`() {
        val glass = glassOf(DarkColorScheme.layered(), AppSettings.DefaultTransparency, BackgroundTone.of(images.getValue("纯黑")))
        assertEquals(0.6f * 0.55f, glass.veil.alpha, 0.01f)
    }
}
