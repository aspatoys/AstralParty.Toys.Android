package com.hiynet.aspatoys.ui.market

import org.junit.Assert.assertEquals
import org.junit.Test

class DetailActionTest {
    private fun label(version: String, installed: String = "", newer: Boolean = false, windowsOnly: Boolean = false, builtIn: Boolean = false) =
        DetailAction.of(version, windowsOnly, installed, newer, builtIn).label

    @Test
    fun theButtonSaysWhatWillHappen() {
        assertEquals("安装 1.4.5", label("1.4.5"))
        assertEquals("可安装", label("1.4.5", windowsOnly = true))
        assertEquals("更新到 1.4.5", label("v1.4.5", installed = "1.4.4", newer = true))
        assertEquals("已安装 1.4.5，重新安装", label("1.4.5", installed = "v1.4.5"))
        assertEquals("换成 1.2.0", label("1.2.0", installed = "1.4.5"))
        assertEquals(false, DetailAction.of("1.0", windowsOnly = false, installed = "", newer = false, builtIn = true).enabled)
    }
}
