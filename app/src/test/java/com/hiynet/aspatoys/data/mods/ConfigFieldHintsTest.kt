package com.hiynet.aspatoys.data.mods

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 说明文字都取自真实模组（集火南希露、筹码置顶、音效替换、多语言、星币商店）。 */
class ConfigFieldHintsTest {
    private fun hints(json: String, key: String, comment: String): ConfigFieldHints {
        val text = """{ "$key": $json, "_comments": { "$key": { "zh-Hans": ${ModConfigText.quote(comment)} } } }"""
        return ConfigFieldHints.of(ModConfigText.parse(text)!!.fields.single())
    }

    @Test
    fun titleIsTheFirstPhraseAndTheParenthesisJoinsTheNote() {
        val key = hints("\"X\"", "focusKey", "一键集火快捷键（默认 X）：鼠标悬停在角色或顶部头像上时按下，立即向全场广播「集火目标」。")
        assertEquals("一键集火快捷键", key.title)
        assertEquals("默认 X。鼠标悬停在角色或顶部头像上时按下，立即向全场广播「集火目标」。", key.note)
        assertEquals(ConfigControl.Key, key.control)
        assertEquals("\"X\"", key.defaultToken)

        val size = hints("30", "iconSize", "图标边长，默认 30，范围 16～64；一行空间不足时自动缩小。")
        assertEquals("图标边长", size.title)
        assertEquals("默认 30，范围 16～64；一行空间不足时自动缩小。", size.note)
        assertEquals("30", size.defaultToken)

        val enabled = hints("true", "enabled", "总开关：开启后生效。")
        assertEquals("总开关", enabled.title)
        assertEquals("开启后生效。", enabled.note)
        assertNull(enabled.defaultToken)

        assertEquals("启用音效方案替换功能", hints("true", "enabled", "是否启用音效方案替换功能。").title)
        assertEquals("Cooldown in seconds", hints("2", "cooldownSeconds", "Cooldown in seconds").title)
    }

    @Test
    fun unreadableDescriptionsFallBackToTheFieldName() {
        assertEquals("cooldownSeconds", hints("2", "cooldownSeconds", "").title)
        val long = "在自定义房间缺人时不自动补充人机而是等待其他玩家加入并在人数达到要求之后再开始这一局"
        val hint = hints("true", "waitForPlayers", long)
        assertEquals("waitForPlayers", hint.title)
        assertEquals(long, hint.note)
        assertEquals("odd", hints("1", "odd", "（只有括号）").title)
    }

    @Test
    fun rangesBecomeSlidersOnlyWhenTheCurrentValueFits() {
        assertEquals(ConfigControl.Range(16.0, 64.0, 1.0), hints("30", "iconSize", "图标边长，默认 30，范围 16～64").control)
        val volume = hints("1.0", "sfxVolume", "音效通道全局倍率（0.0 ~ 2.0）。").control as ConfigControl.Range
        assertEquals(0.05, volume.step, 1e-9)
        val wide = hints("800", "delayMs", "延迟，范围 0-5000").control as ConfigControl.Range
        assertEquals(100.0, wide.step, 1e-9)
        // 现在的值已经超出说明写的范围：不能用滑杆把它悄悄夹回去。
        assertEquals(ConfigControl.Number(10.0), hints("100", "iconSize", "图标边长，范围 16～64").control)
        assertEquals(ConfigControl.Number(1.0), hints("3", "offsetY", "相对星币数字下边缘的垂直偏移，默认 3，正数向下。").control)
    }

    @Test
    fun optionsNeedTheCurrentValueToBeOneOfThem() {
        val comment = "当前语言：auto / zh / en / ja / tc。也可以在游戏「设置→屏幕→语言」里切换。"
        assertEquals(ConfigControl.Choice(listOf("auto", "zh", "en", "ja", "tc")), hints("\"auto\"", "language", comment).control)
        assertEquals(ConfigControl.Text, hints("\"ko\"", "language", comment).control)
        assertEquals(ConfigControl.Text, hints("\"hud\"", "activeScheme", "当前生效的音效方案目录标识（对应 audio-schemes/<标识>）。").control)
        assertEquals(ConfigControl.Choice(listOf("hold", "Toggle")), hints("\"hold\"", "pressMode", "").control)
    }

    @Test
    fun keyFieldsAcceptKeysChordsAndEmptyButNotSecrets() {
        assertEquals(ConfigControl.Key, hints("\"\"", "warnKey", "一键小心快捷键（默认空）：按下。").control)
        assertEquals("\"\"", hints("\"H\"", "warnKey", "一键小心快捷键（默认空）：按下。").defaultToken)
        assertEquals(ConfigControl.Key, hints("\"LeftControl+X\"", "toggleKey", "").control)
        assertEquals(ConfigControl.Text, hints("\"abc123\"", "toggleKey", "").control)
        assertEquals(ConfigControl.Text, hints("\"\"", "apiKey", "").control)
    }

    @Test
    fun switchDefaultsAreRead() {
        assertEquals("true", hints("false", "unlockPvpMark", "解锁 PVP 模式标点系统（默认开启）：解除限制。").defaultToken)
        assertEquals("false", hints("true", "overrideWheel", "覆写标点轮盘（默认关闭）：开启后改写。").defaultToken)
        assertNull(hints("true", "x", "默认按键不可用").defaultToken)
    }

    @Test
    fun numbersKeepTheirOriginalStyle() {
        assertEquals("100.0", ConfigFieldHints.numberToken(100.0, "90.0"))
        assertEquals("100", ConfigFieldHints.numberToken(100.0, "90"))
        assertEquals("0.35", ConfigFieldHints.numberToken(0.35000000000000003, "1.0"))
        assertEquals("1.5", ConfigFieldHints.numberToken(1.5, "1"))
        assertEquals(16.0, ConfigFieldHints.snap(3.0, ConfigControl.Range(16.0, 64.0, 1.0)), 0.0)
        assertEquals(0.35, ConfigFieldHints.snap(0.3612, ConfigControl.Range(0.0, 2.0, 0.05)), 1e-9)
    }

    @Test
    fun keyLabelsReadLikeAKeyboard() {
        assertEquals("1", KeyNames.label("Alpha1"))
        assertEquals("左 Ctrl + X", KeyNames.label("LeftControl+X"))
        assertEquals("小键盘 3", KeyNames.label("Keypad3"))
        assertEquals("未设置", KeyNames.label("None"))
        assertTrue(KeyNames.isChord("f3"))
        assertFalse(KeyNames.isChord("X+"))
        assertTrue(KeyNames.Groups.flatMap { it.keys }.all(KeyNames::isChord))
    }
}
