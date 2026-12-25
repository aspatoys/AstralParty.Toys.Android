package com.hiynet.aspatoys.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class SeedSchemeTest {
    private val seeds = PresetColor.entries.map { it.seed } + List(24) { toneColor(it * 15.0, 0.17, 60.0) } +
        listOf(Color.White, Color.Black, Color.Gray, Color.Yellow, Color.Blue)

    private fun ColorScheme.pairs() = listOf(
        "onSurface/background" to (onSurface to background),
        "onSurface/surfaceContainerHighest" to (onSurface to surfaceContainerHighest),
        "onSurfaceVariant/surfaceContainerLow" to (onSurfaceVariant to surfaceContainerLow),
        "onSurfaceVariant/surfaceContainerHigh" to (onSurfaceVariant to surfaceContainerHigh),
        "onPrimary/primary" to (onPrimary to primary),
        "onPrimaryContainer/primaryContainer" to (onPrimaryContainer to primaryContainer),
        "onSecondary/secondary" to (onSecondary to secondary),
        "onSecondaryContainer/secondaryContainer" to (onSecondaryContainer to secondaryContainer),
        "onTertiary/tertiary" to (onTertiary to tertiary),
        "onTertiaryContainer/tertiaryContainer" to (onTertiaryContainer to tertiaryContainer),
        "onError/error" to (onError to error),
        "onErrorContainer/errorContainer" to (onErrorContainer to errorContainer),
        "inverseOnSurface/inverseSurface" to (inverseOnSurface to inverseSurface),
    )

    @Test
    fun `every seed gives readable light and dark schemes`() {
        val schemes = seeds.flatMap { listOf(seedScheme(it, false), seedScheme(it, true)) } +
            PresetColor.entries.flatMap { listOf(it.scheme(false), it.scheme(true)) }
        schemes.forEach { scheme ->
            val panel = scheme.layered()
            (scheme.pairs() + panel.pairs() + ("主色/面板" to (panel.primary to panel.surfaceContainerLow))).forEach { (name, pair) ->
                val value = contrast(pair.first, pair.second)
                assertTrue("$name 只有 $value（主色 ${hexOf(scheme.primary)}）", value >= 4.5f)
            }
        }
    }

    @Test
    fun `pink keeps the exact desktop colours`() {
        assertEquals("#F43F7E", hexOf(PresetColor.PINK.scheme(true).primary))
        assertEquals("#D91B60", hexOf(PresetColor.PINK.scheme(false).primary))
    }

    @Test
    fun `tone colour hits the requested tone and hue`() {
        for (hue in 0 until 360 step 30) for (tone in listOf(10, 40, 80, 95)) {
            val tint = toneColor(hue.toDouble(), 0.08, tone.toDouble()).tint()
            assertEquals(tone.toDouble(), tint.tone, 0.6)
            if (tint.chroma > 0.03) assertTrue("$hue → ${tint.hue}", abs((tint.hue - hue + 540) % 360 - 180) < 4)
        }
    }

    @Test
    fun `presets are easy to tell apart`() {
        val colours = PresetColor.entries.map { it.scheme(true).primary }
        for (i in colours.indices) for (j in 0 until i) {
            val a = colours[i]
            val b = colours[j]
            val distance = abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)
            assertTrue("${PresetColor.entries[i].label} 和 ${PresetColor.entries[j].label} 太像", distance > 0.3f)
        }
    }

    @Test
    fun `image seed picks the vivid colour, not the big dull area`() {
        val dull = 0xFF2A2C30.toInt()
        val red = 0xFFD02030.toInt()
        val seed = imageSeed(IntArray(1000) { if (it % 10 == 0) red else dull }).tint()
        assertEquals(Color(red).tint().hue, seed.hue, 4.0)
        assertTrue(imageSeed(IntArray(100) { 0xFF808080.toInt() }).tint().chroma < 0.01)
        // 全透明的图不会算出奇怪的结果。
        assertEquals(Color.Gray, imageSeed(IntArray(10)))
    }

    @Test
    fun `theme colour survives saving`() {
        val choices = listOf(ThemeColor.Wallpaper, ThemeColor.Image, ThemeColor.Custom(Color(0xFF123456))) + PresetColor.entries.map { ThemeColor.Preset(it) }
        choices.forEach { assertEquals(it, ThemeColor.fromPreference(it.preferenceValue)) }
        assertEquals(ThemeColor.Wallpaper, ThemeColor.fromPreference("preset:gone"))
        assertEquals(ThemeColor.Wallpaper, ThemeColor.fromPreference("乱写"))
    }

    @Test
    fun `hex input accepts the usual spellings`() {
        assertEquals(Color(0xFFF43F7E), parseHex("#f43f7e"))
        assertEquals(Color(0xFFF43F7E), parseHex(" F43F7E "))
        assertEquals(Color(0xFFFF0088), parseHex("#F08"))
        listOf("", "#", "#12345", "#GG0000", "-12345", "1234567").forEach { assertNull(it, parseHex(it)) }
    }
}
