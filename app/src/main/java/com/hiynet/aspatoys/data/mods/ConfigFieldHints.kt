package com.hiynet.aspatoys.data.mods

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

/** 一个配置字段在手机上用什么控件改。 */
sealed interface ConfigControl {
    data object Toggle : ConfigControl

    /** 快捷键：点开从键盘面板里选，不用手打按键名。 */
    data object Key : ConfigControl

    /** 说明里写了几个可选值，当前值就是其中之一。 */
    data class Choice(val options: List<String>) : ConfigControl

    /** 说明里写了范围，当前值也在范围里。 */
    data class Range(val min: Double, val max: Double, val step: Double) : ConfigControl

    /** 没有范围的数字，只给加减按钮。 */
    data class Number(val step: Double) : ConfigControl

    data object Text : ConfigControl

    data object ReadOnly : ConfigControl
}

/**
 * 从字段名和 `_comments` 说明里读出的界面信息。
 *
 * 只是显示方式上的提示：任何一项读不准都退回普通输入框，不影响写回配置的内容。
 */
data class ConfigFieldHints(
    /** 给人看的名字。说明里取不出短句时就是字段名本身。 */
    val title: String,
    /** 去掉标题之后剩下的说明。 */
    val note: String,
    val control: ConfigControl,
    /** 说明里写的默认值，已经是能写进 JSON 的字面量；没写或读不准时为 null。 */
    val defaultToken: String? = null,
) {
    companion object {
        fun of(field: ConfigField): ConfigFieldHints {
            val description = field.description.trim()
            val (title, note) = split(field.key, description)
            val control = control(field, description)
            return ConfigFieldHints(title, note, control, default(field, control, description))
        }

        // ============================== 标题 ==============================

        /** 标题最长 24 个汉字（两行）；再长就不像标题了，改用字段名。 */
        private const val MaxTitleWidth = 48
        private val TitleEnd = Regex("[：:，,。；;、\\n（(]|\\.(?=\\s|$)")
        private val LeadingNote = Regex("^[（(]([^（）()]*)[）)]\\s*[：:，,。；;、.]?\\s*")

        private fun split(key: String, description: String): Pair<String, String> {
            val end = TitleEnd.find(description)?.range?.first ?: description.length
            val head = description.substring(0, end).trim().removePrefix("是否").trim()
            if (head.isEmpty() || width(head) > MaxTitleWidth) return key to description
            var rest = description.substring(end)
            // 「快捷键（默认 X）：按下后……」：括号里的话接到后面的说明前面，不留半截括号。
            val note = LeadingNote.find(rest)
            rest = if (note == null) rest.trimStart('：', ':', '，', ',', '。', '；', ';', '、', '.', ' ', '\n')
            else listOf(note.groupValues[1].trim(), rest.substring(note.range.last + 1).trim()).filter { it.isNotEmpty() }.joinToString("。")
            return head to rest.trim()
        }

        private fun width(text: String) = text.sumOf { (if (it.code < 0x2E80) 1 else 2).toInt() }

        // ============================== 控件 ==============================

        private const val Num = "(-?\\d+(?:\\.\\d+)?)"
        private const val To = "\\s*(?:～|~|–|—|-|到|至)\\s*"
        private val Ranges = listOf(
            Regex("(?:范围|範圍|[Rr]ange)\\s*(?:是|为|為|：|:)?\\s*$Num$To$Num"),
            Regex("[（(]\\s*$Num$To$Num\\s*[）)]"),
        )
        private val Options = Regex("[A-Za-z0-9_-]+(?:\\s*/\\s*[A-Za-z0-9_-]+)+")

        /** 说明里没写、但几个常见模组都用的固定取值（和悬浮窗里的一致）。 */
        private val KnownOptions = mapOf("pressmode" to listOf("Hold", "Toggle"))

        private fun control(field: ConfigField, description: String): ConfigControl = when (field.kind) {
            ConfigKind.BOOLEAN -> ConfigControl.Toggle
            ConfigKind.OTHER -> ConfigControl.ReadOnly
            ConfigKind.TEXT -> when {
                isKeyField(field.key) && KeyNames.isChord(field.display) -> ConfigControl.Key
                else -> options(field, description)?.let(ConfigControl::Choice) ?: ConfigControl.Text
            }
            ConfigKind.NUMBER -> range(field, description) ?: ConfigControl.Number(plainStep(field))
        }

        /** 名字以 Key 结尾的是快捷键（和 Win 版同一条约定）；密钥、令牌一类的不算。 */
        private fun isKeyField(key: String): Boolean {
            val lower = key.lowercase()
            if (listOf("api", "secret", "token", "license", "access", "public", "private").any { it in lower }) return false
            return lower == "hotkey" || (lower.length > 3 && lower.endsWith("key"))
        }

        private fun options(field: ConfigField, description: String): List<String>? {
            val current = field.display.trim()
            KnownOptions[field.key.lowercase()]?.let { known ->
                // 保留文件里现在的大小写写法，不然选中项对不上。
                if (known.any { it.equals(current, ignoreCase = true) }) return known.map { if (it.equals(current, true)) current else it }
            }
            return Options.findAll(description)
                .map { match -> match.value.split('/').map(String::trim).distinct() }
                .firstOrNull { it.size in 2..8 && current in it }
        }

        private fun range(field: ConfigField, description: String): ConfigControl.Range? {
            val value = field.display.toDoubleOrNull() ?: return null
            for (pattern in Ranges) for (match in pattern.findAll(description)) {
                val (low, high) = match.destructured
                val min = low.toDouble()
                val max = high.toDouble()
                if (min >= max || value !in min..max) continue
                val whole = listOf(low, high, field.token).none { '.' in it }
                val step = niceStep((max - min) / 50)
                return ConfigControl.Range(min, max, if (whole) step.coerceAtLeast(1.0) else step)
            }
            return null
        }

        /** 向上取到 1、2、5 的整十倍，拖一下的变化是个好读的数。 */
        private fun niceStep(raw: Double): Double {
            val unit = 10.0.pow(floor(log10(raw)))
            return listOf(1.0, 2.0, 5.0, 10.0).first { it * unit >= raw * 0.999 } * unit
        }

        private fun plainStep(field: ConfigField): Double {
            val value = abs(field.display.toDoubleOrNull() ?: 0.0)
            if ('.' in field.token) return if (value >= 10) 1.0 else if (value <= 1) 0.1 else 0.5
            return when {
                value >= 1000 -> 100.0
                value >= 100 -> 10.0
                value >= 20 -> 5.0
                else -> 1.0
            }
        }

        // ============================== 默认值 ==============================

        private val DefaultWord = Regex("(?:默认(?:值|为|是)*|預設(?:值|為|是)*|[Dd]efaults?(?:\\s+to)?)\\s*[：:]?\\s*(开启|打开|启用|关闭|停用|空|不绑定|-?\\d+(?:\\.\\d+)?|[A-Za-z][A-Za-z0-9_+-]*)")

        private fun default(field: ConfigField, control: ConfigControl, description: String): String? {
            val word = DefaultWord.find(description)?.groupValues?.get(1) ?: return null
            return when (control) {
                ConfigControl.Toggle -> when (word) {
                    "开启", "打开", "启用", "true", "on" -> "true"
                    "关闭", "停用", "false", "off" -> "false"
                    else -> null
                }
                is ConfigControl.Range, is ConfigControl.Number -> word.toDoubleOrNull()?.let { numberToken(it, field.token) }
                ConfigControl.Key -> when {
                    word == "空" || word == "不绑定" -> ModConfigText.quote("")
                    KeyNames.isChord(word) -> ModConfigText.quote(word)
                    else -> null
                }
                is ConfigControl.Choice -> word.takeIf { it in control.options }?.let(ModConfigText::quote)
                ConfigControl.Text, ConfigControl.ReadOnly -> null
            }
        }

        // ============================== 数字写法 ==============================

        /** 把数字写成和原来一样的样子：原来带小数点的继续带（`1.0`），整数仍是整数。 */
        fun numberToken(value: Double, original: String): String {
            val rounded = (value * 10_000).roundToLong() / 10_000.0
            val whole = rounded == floor(rounded) && abs(rounded) < 1e15
            return when {
                !whole -> rounded.toBigDecimal().stripTrailingZeros().toPlainString()
                '.' in original -> "${rounded.toLong()}.0"
                else -> rounded.toLong().toString()
            }
        }

        /** 按 [control] 的步长对齐并夹在范围里。 */
        fun snap(value: Double, control: ConfigControl.Range): Double =
            (control.min + ((value - control.min) / control.step).roundToLong() * control.step).coerceIn(control.min, control.max)
    }
}

/** 模组配置里用的按键名（Unity `KeyCode`），写法和 Win 版采集到的一致。 */
object KeyNames {
    class Group(val title: String, val keys: List<String>)

    val Groups = listOf(
        Group("字母", ('A'..'Z').map(Char::toString)),
        Group("数字", ('1'..'9').map { "Alpha$it" } + "Alpha0"),
        Group("功能键", (1..12).map { "F$it" }),
        Group("控制键", listOf("LeftControl", "LeftShift", "LeftAlt", "RightControl", "RightShift", "RightAlt", "Tab", "CapsLock", "Space", "Return", "Escape", "Backspace")),
        Group("方向和编辑", listOf("UpArrow", "DownArrow", "LeftArrow", "RightArrow", "Insert", "Delete", "Home", "End", "PageUp", "PageDown")),
        Group("符号", listOf("BackQuote", "Minus", "Equals", "LeftBracket", "RightBracket", "Backslash", "Semicolon", "Quote", "Comma", "Period", "Slash")),
        Group("小键盘", (0..9).map { "Keypad$it" } + listOf("KeypadPlus", "KeypadMinus", "KeypadMultiply", "KeypadDivide", "KeypadPeriod", "KeypadEnter")),
    )

    private val Known: Set<String> = Groups.flatMap { it.keys }.map(String::lowercase).toSet() +
        setOf("mouse0", "mouse1", "mouse2", "mouse3", "mouse4", "none", "ctrl", "control", "shift", "alt", "pause", "print", "scrolllock", "numlock", "menu", "leftwindows", "rightwindows")

    /** 空、单个按键，或者 `LeftControl+X` 这样的组合。 */
    fun isChord(value: String): Boolean {
        val text = value.trim()
        return text.isEmpty() || text.split('+').all { it.trim().lowercase() in Known }
    }

    fun isUnbound(value: String): Boolean = value.isBlank() || value.trim().equals("None", ignoreCase = true)

    private val Labels = mapOf(
        "leftcontrol" to "左 Ctrl", "rightcontrol" to "右 Ctrl", "leftshift" to "左 Shift", "rightshift" to "右 Shift",
        "leftalt" to "左 Alt", "rightalt" to "右 Alt", "leftwindows" to "左 Win", "rightwindows" to "右 Win",
        "space" to "空格", "return" to "回车", "escape" to "Esc", "backspace" to "退格", "capslock" to "大写锁定",
        "uparrow" to "↑", "downarrow" to "↓", "leftarrow" to "←", "rightarrow" to "→",
        "backquote" to "`", "minus" to "-", "equals" to "=", "leftbracket" to "[", "rightbracket" to "]",
        "backslash" to "\\", "semicolon" to ";", "quote" to "'", "comma" to ",", "period" to ".", "slash" to "/",
        "keypadplus" to "小键盘 +", "keypadminus" to "小键盘 -", "keypadmultiply" to "小键盘 ×", "keypaddivide" to "小键盘 ÷",
        "keypadperiod" to "小键盘 .", "keypadenter" to "小键盘回车",
        "mouse0" to "鼠标左键", "mouse1" to "鼠标右键", "mouse2" to "鼠标中键", "mouse3" to "鼠标侧键 1", "mouse4" to "鼠标侧键 2",
    )

    /** 界面上显示的样子，例如 `Alpha1` → `1`、`LeftControl+X` → `左 Ctrl + X`。 */
    fun label(value: String): String {
        if (isUnbound(value)) return "未设置"
        return value.split('+').joinToString(" + ") { part ->
            val key = part.trim()
            val lower = key.lowercase()
            Labels[lower] ?: when {
                lower.startsWith("alpha") && lower.length == 6 -> key.substring(5)
                lower.startsWith("keypad") && lower.length == 7 -> "小键盘 ${key.substring(6)}"
                else -> key
            }
        }
    }
}
