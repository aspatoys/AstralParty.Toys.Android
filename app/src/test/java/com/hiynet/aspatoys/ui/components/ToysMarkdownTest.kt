package com.hiynet.aspatoys.ui.components

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ToysMarkdownTest {
    private fun inline(text: String) = ToysMarkdown.inline(text, SpanStyle(), SpanStyle()) {}
    private fun links(text: String) = inline(text).let { all -> all.getLinkAnnotations(0, all.length).map { (it.item as LinkAnnotation.Clickable).tag to all.text.substring(it.start, it.end) } }

    /** 摘自市场里的真实说明。 */
    @Test
    fun readsRealReadmes() {
        val blocks = ToysMarkdown.parse(
            """
            # 缺人时不补人机（CesiumLoader 版）

            <p align="left">
              <img src="icon.png" width="96" alt="icon">
            </p>

            > **游戏：吉星派对（Astral Party）**
            >
            > 把 `NoBotMod.dll` 放进去

            | | 说明 |
            |---|---|
            | 载体 | `NoBotMod.dll` |

            1. 关闭游戏
            2. 复制到：

               ```text
               游戏目录/
               ├─ NoBotMod.dll
               ```
            ---
            第一行
            第二行
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                MarkdownBlock.Heading(1, "缺人时不补人机（CesiumLoader 版）"),
                MarkdownBlock.Quote("**游戏：吉星派对（Astral Party）**\n把 `NoBotMod.dll` 放进去"),
                MarkdownBlock.Item(0, "•", "说明"),
                MarkdownBlock.Item(0, "•", "载体：`NoBotMod.dll`"),
                MarkdownBlock.Item(0, "1.", "关闭游戏"),
                MarkdownBlock.Item(0, "2.", "复制到："),
                MarkdownBlock.Code("游戏目录/\n├─ NoBotMod.dll"),
                MarkdownBlock.Paragraph("第一行\n第二行"),
            ),
            blocks,
        )
    }

    @Test
    fun inlineMarksDisappearAndLinksWork() {
        assertEquals("牌一变就再查 ServiceUrl 改成 a*b*c", inline("**牌一变**就再查 `ServiceUrl` 改成 a*b*c").text)
        assertEquals(listOf("https://github.com/a/b" to "仓库"), links("见 [仓库](https://github.com/a/b)。"))
        assertEquals(listOf("https://forge.hiynet.com/x" to "https://forge.hiynet.com/x"), links("地址 https://forge.hiynet.com/x。"))
        assertEquals(emptyList<Any>(), links("[坏的](javascript:alert)"))
        assertEquals("坏的", inline("[坏的](javascript:alert)").text)
        // 认不出的写法原样留着。
        assertEquals("[color=red]名字[/color] 1 < 2", inline("[color=red]名字[/color] 1 < 2").text)
    }

    @Test
    fun unfinishedBlocksKeepTheirText() {
        assertEquals(listOf(MarkdownBlock.Code("半截")), ToysMarkdown.parse("```\n半截"))
        assertEquals(emptyList<MarkdownBlock>(), ToysMarkdown.parse("\n<br>\n![x](y)\n"))
        assertEquals(listOf(MarkdownBlock.Item(1, "•", "子项\n续行")), ToysMarkdown.parse("  - 子项\n    续行"))
    }
}
