package com.hiynet.aspatoys.ui.customize

import androidx.compose.runtime.saveable.SaverScope
import com.hiynet.aspatoys.data.background.HomeBackgroundRepository
import com.hiynet.aspatoys.data.contentpatcher.ContentPackSummary
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.skinchance.SkinChanceRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomizePageTest {

    private fun roundTrip(page: CustomizePage): CustomizePage? {
        val saved = with(CustomizePage.Saver) { SaverScope { true }.save(page) }!!
        return CustomizePage.Saver.restore(saved)
    }

    @Test
    fun pagesSurviveBeingSaved() {
        for (page in listOf(CustomizePage.Directory, CustomizePage.Tab(CustomizeTab.FONTS), CustomizePage.Pack("Cards.my:pack"))) {
            assertEquals(page, roundTrip(page))
        }
    }

    @Test
    fun editorIsNotSavedAndUnknownPagesFallBackToTheDirectory() {
        // 编辑器的内容不在保存的状态里，恢复时只能回首页。
        assertEquals(CustomizePage.Directory, roundTrip(CustomizePage.Editor("pack")))
        assertEquals(CustomizePage.Directory, CustomizePage.Saver.restore("tab:REMOVED"))
        assertEquals(CustomizePage.Directory, CustomizePage.Saver.restore(""))
    }

    @Test
    fun packSubtitleListsOnlyWhatItReplaces() {
        val pack = ContentPackSummary("a", "a", "a")
        assertEquals("还是空的", packContents(pack))
        assertEquals("卡面 12 处，音效 3 处", packContents(pack.copy(cardRules = 12, audioRules = 3)))
        assertEquals("其他 1 处", packContents(pack.copy(otherRules = 1)))
    }

    @Test
    fun directoryShowsTheCurrentFont() {
        val base = GameFontPicker.Selection("游戏默认", "default", titles = true, installed = true, enabled = true)
        assertEquals("默认", fontLabel(base))
        assertEquals("跟随手机", fontLabel(base.copy(label = "跟随手机主题", id = "theme")))
        assertEquals("霞鹜文楷", fontLabel(base.copy(label = "霞鹜文楷", id = "file#0")))
        assertEquals("未安装", fontLabel(base.copy(installed = false)))
    }

    @Test
    fun directoryShowsTheHomeBackgroundAndSkinState() {
        val ready = HomeBackgroundRepository.Status(loaderReady = true, modInstalled = true)
        assertNull(homeBackgroundLabel(HomeBackgroundRepository.Status()))
        assertEquals("未安装", homeBackgroundLabel(HomeBackgroundRepository.Status(loaderReady = true)))
        assertEquals("视频", homeBackgroundLabel(ready.copy(mode = "video")))
        assertEquals("图片", homeBackgroundLabel(ready.copy(mode = "image")))
        assertEquals("默认", homeBackgroundLabel(ready.copy(mode = "off")))

        val mod = ModLocation(SkinChanceRepository.ModId, installed = true, enabled = true, dir = "", version = "")
        assertEquals("已开启", skinLabel(mod))
        assertEquals("已关闭", skinLabel(mod.copy(enabled = false)))
        assertEquals("未安装", skinLabel(mod.copy(installed = false, enabled = false)))
    }

    @Test
    fun skinRowSaysWhichStagesHaveImages() {
        fun stage(hp: Int, image: String, has: Boolean) = SkinChanceRepository.Stage(hp, hp, image, 1.0, 0.0, 0.0, has)
        val skin = SkinChanceRepository.Skin("s", 1, "皮肤", 1, "角色", folderExists = true, configExists = true, error = "", stages = listOf(
            stage(40, "b.png", true), stage(100, "0", false), stage(70, "a.png", true), stage(20, "c.png", false),
        ))
        assertEquals("70%、40% 已换图，20% 缺图", skinStages(skin))
        assertEquals("", skinStages(skin.copy(configExists = false)))
        assertEquals("", skinStages(skin.copy(stages = listOf(stage(100, "0", false)))))
    }
}
