package com.hiynet.aspatoys.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class InkTokensTest {

    private fun check(text: String, expected: List<String>) {
        val tokens = inkTokens(text)
        assertEquals(expected, tokens)
        assertEquals(text, tokens.joinToString(""))
    }

    @Test
    fun cjkSplitsPerCharacterAndKeepsLatinWordsWhole() {
        check("正在校验 SHA-256…", listOf("正", "在", "校", "验 ", "SHA-256…"))
    }

    @Test
    fun punctuationSticksToPreviousTokenAndOpeningBracketToNext() {
        check("完成，共（3/20）项", listOf("完", "成，", "共", "（3/20）", "项"))
    }

    @Test
    fun latinSentenceKeepsSpacesOnPreviousWord() {
        check("Downloading 1.2 MB", listOf("Downloading ", "1.2 ", "MB"))
    }

    @Test
    fun emptyTextHasNoTokens() {
        check("", emptyList())
    }
}
