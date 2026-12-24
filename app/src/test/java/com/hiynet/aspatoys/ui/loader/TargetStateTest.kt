package com.hiynet.aspatoys.ui.loader

import com.hiynet.aspatoys.data.apps.TargetApp
import org.junit.Assert.assertEquals
import org.junit.Test

class TargetStateTest {

    @Test
    fun ordinaryAppsStayQuietUntilSelected() {
        val app = TargetApp("com.example.notes", label = "便签")
        assertEquals("", targetState(app, selected = false))
        assertEquals("不认识的渠道", targetState(app, selected = true))
    }

    @Test
    fun knownGameShowsItsLoader() {
        val game = TargetApp("com.feimo.astralparty", knownChannel = true, hasLoader = true)
        assertEquals("已装加载器", targetState(game, selected = true))
        assertEquals("没有安装", targetState(game.copy(installed = false, hasLoader = false), selected = true))
    }
}
