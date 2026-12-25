package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight

/** 说明文字里的一段。 */
internal sealed interface MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock
    data class Paragraph(val text: String) : MarkdownBlock
    data class Item(val depth: Int, val marker: String, val text: String) : MarkdownBlock
    data class Quote(val text: String) : MarkdownBlock
    data class Code(val text: String) : MarkdownBlock
}

/**
 * 够看作者说明和更新日志的 Markdown：标题、列表、引用、代码块、表格、粗斜体、行内代码和链接。
 *
 * 图片和 HTML 标签直接去掉（手机上看的是文字）；表格一行一段。认不出的写法原样显示，不会丢字。
 */
internal object ToysMarkdown {
    private val Heading = Regex("^(#{1,6})\\s+(.*?)\\s*#*$")
    private val Item = Regex("^(\\s*)([-*+]|\\d{1,3}[.)])\\s+(.*)$")
    private val Rule = Regex("^\\s*([-*_])(\\s*\\1){2,}\\s*$")
    private val TableRule = Regex("^\\s*\\|?[\\s:|-]*-[\\s:|-]*$")
    private val Image = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val Comment = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val Tag = Regex("</?[A-Za-z][A-Za-z0-9-]*(?:\\s[^<>]*)?/?>")

    fun parse(source: String): List<MarkdownBlock> {
        val blocks = mutableListOf<MarkdownBlock>()
        val paragraph = StringBuilder()
        fun flush() {
            if (paragraph.isNotBlank()) blocks += MarkdownBlock.Paragraph(paragraph.toString().trim())
            paragraph.clear()
        }
        val lines = source.replace("\r\n", "\n").replace('\r', '\n').replace(Comment, "").split('\n')
        var index = 0
        while (index < lines.size) {
            val raw = lines[index++]
            val fence = raw.trimStart().takeWhile { it == '`' || it == '~' }
            if (fence.length >= 3) {
                flush()
                val code = mutableListOf<String>()
                while (index < lines.size && !lines[index].trim().let { it.length >= fence.length && it.all { c -> c == fence[0] } }) code += lines[index++]
                index++
                if (code.any { it.isNotBlank() }) blocks += MarkdownBlock.Code(code.joinToString("\n").trimIndent().trimEnd())
                continue
            }
            val line = raw.replace(Image, "").replace(Tag, "").trimEnd()
            val heading = Heading.matchEntire(line.trimStart())
            val item = Item.matchEntire(line)
            when {
                line.isBlank() -> {
                    // 只有一张图的那一行去掉图之后也是空的，同样当作分段。
                    flush()
                }
                Rule.matches(line) -> flush()
                heading != null -> {
                    flush()
                    if (heading.groupValues[2].isNotBlank()) blocks += MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2])
                }
                item != null -> {
                    flush()
                    val (indent, marker, text) = item.destructured
                    blocks += MarkdownBlock.Item(indent.replace("\t", "    ").length / 2, if (marker[0].isDigit()) marker else "•", text)
                }
                line.trimStart().startsWith(">") -> {
                    flush()
                    val text = line.trimStart().trimStart('>').trim()
                    val last = blocks.lastOrNull()
                    if (last is MarkdownBlock.Quote) blocks[blocks.lastIndex] = MarkdownBlock.Quote((last.text + "\n" + text).trim())
                    else if (text.isNotEmpty()) blocks += MarkdownBlock.Quote(text)
                }
                line.trimStart().startsWith("|") -> {
                    flush()
                    if (!TableRule.matches(line)) {
                        val cells = line.trim().trim('|').split('|').map { it.trim() }.filter { it.isNotEmpty() }
                        if (cells.isNotEmpty()) blocks += MarkdownBlock.Item(0, "•", cells.joinToString("："))
                    }
                }
                // 缩进的续行接在上一条列表后面。
                raw.startsWith("  ") && paragraph.isEmpty() && blocks.lastOrNull() is MarkdownBlock.Item -> {
                    val last = blocks.last() as MarkdownBlock.Item
                    blocks[blocks.lastIndex] = last.copy(text = last.text + "\n" + line.trim())
                }
                else -> paragraph.append(if (paragraph.isEmpty()) "" else "\n").append(line.trim())
            }
        }
        flush()
        return blocks
    }

    private val Inline = Regex(
        "`([^`\\n]+)`" + // 1 行内代码
            "|\\[([^\\]\\n]+)]\\((\\S+?)(?:\\s+\"[^\"]*\")?\\)" + // 2 文字 3 地址
            "|\\*\\*(.+?)\\*\\*|__(.+?)__" + // 4 5 粗体
            "|(?<![\\w*])\\*([^*\\n]+)\\*(?![\\w*])" + // 6 斜体
            "|~~(.+?)~~" + // 7 删除线
            "|(https?://[^\\s<>()\\[\\]（），。；、「」]+)", // 8 裸链接
    )

    /** 行内样式。只有 http(s) 链接能点，其余写法的地址只显示文字。 */
    fun inline(text: String, link: SpanStyle, code: SpanStyle, onOpen: (String) -> Unit): AnnotatedString = buildAnnotatedString {
        fun AnnotatedString.Builder.link(label: String, url: String) {
            if (!url.startsWith("https://", true) && !url.startsWith("http://", true)) append(label)
            else withLink(LinkAnnotation.Clickable(url, TextLinkStyles(link)) { onOpen(url) }) { append(label) }
        }
        var at = 0
        for (match in Inline.findAll(text)) {
            append(text, at, match.range.first)
            at = match.range.last + 1
            val groups = match.groupValues
            when {
                groups[1].isNotEmpty() -> withStyle(code) { append(groups[1]) }
                groups[2].isNotEmpty() -> link(groups[2].replace("**", "").replace("`", ""), groups[3])
                groups[4].isNotEmpty() || groups[5].isNotEmpty() ->
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(inline(groups[4].ifEmpty { groups[5] }, link, code, onOpen)) }
                groups[6].isNotEmpty() -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(groups[6]) }
                groups[7].isNotEmpty() -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(groups[7]) }
                else -> link(groups[8].trimEnd('.', ',', ';', ':'), groups[8].trimEnd('.', ',', ';', ':')).also {
                    append(groups[8].substring(groups[8].trimEnd('.', ',', ';', ':').length))
                }
            }
        }
        append(text, at, text.length)
    }
}

/** 把作者写的说明画出来。[onOpen] 在点链接时调用。 */
@Composable
fun MarkdownText(source: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val blocks = remember(source) { ToysMarkdown.parse(source) }
    val linkStyle = SpanStyle(color = scheme.primary, textDecoration = TextDecoration.Underline)
    val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace, background = scheme.rowHighlight)

    @Composable
    fun styled(text: String) = remember(text, linkStyle, codeStyle) { ToysMarkdown.inline(text, linkStyle, codeStyle, onOpen) }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> Text(
                    styled(block.text),
                    style = if (block.level <= 2) type.titleMedium else type.titleSmall,
                    modifier = Modifier.padding(top = 4.dp).semantics { heading() },
                )
                is MarkdownBlock.Paragraph -> Text(styled(block.text), style = type.bodyMedium)
                is MarkdownBlock.Item -> Row(
                    Modifier.padding(start = (block.depth.coerceAtMost(3) * 16).dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(block.marker, style = type.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(styled(block.text), style = type.bodyMedium)
                }
                is MarkdownBlock.Quote -> Box(
                    Modifier.fillMaxWidth().clip(ToysShape.Small).background(scheme.rowHighlight).padding(horizontal = 12.dp, vertical = 8.dp),
                ) { Text(styled(block.text), style = type.bodySmall, color = scheme.onSurfaceVariant) }
                is MarkdownBlock.Code -> Box(
                    Modifier.fillMaxWidth().clip(ToysShape.Small).background(scheme.rowHighlight)
                        .horizontalScroll(rememberScrollState()).padding(12.dp),
                ) { Text(block.text, style = type.bodySmall, fontFamily = FontFamily.Monospace) }
            }
        }
    }
}
