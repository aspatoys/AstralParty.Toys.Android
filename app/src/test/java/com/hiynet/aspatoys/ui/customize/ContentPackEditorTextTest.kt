package com.hiynet.aspatoys.ui.customize

import com.hiynet.aspatoys.data.audio.AudioCatalogItem
import com.hiynet.aspatoys.data.contentpatcher.ContentPatchEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class ContentPackEditorTextTest {

    private fun row(action: String, channel: String = "Sfx", volume: Float = 1f, loop: Boolean = false) =
        ContentPatcherController.AudioWorkspaceItem(
            AudioCatalogItem(10101, "Play_Click", "Sfx", "点击按钮"), action, channel, volume, loop, customFromFile = "",
        )

    @Test
    fun audioRowDescribesTheChange() {
        assertEquals("已静音", audioRowState(row("mute")))
        assertEquals("已替换", audioRowState(row("replace")))
        assertEquals("已替换，音量 1.50×，循环", audioRowState(row("replace", channel = "Bgm", volume = 1.5f, loop = true)))
        // 只有背景音乐才会循环。
        assertEquals("已替换", audioRowState(row("replace", loop = true)))
        assertEquals("#10101", audioRowState(row("default")).substringBefore('，'))
    }

    @Test
    fun ruleDetailSaysWhatItReplaces() {
        assertEquals("换成 assets/a.png", ruleDetail(ContentPatchEntry(target = "Texture:UT_HandCard_1", fromFile = "assets/a.png")))
        assertEquals("换成 assets/a.usm，全图", ruleDetail(ContentPatchEntry(target = "CardVideo:1", fromFile = "assets/a.usm", fullCard = true)))
        assertEquals("静音", ruleDetail(ContentPatchEntry(target = "Audio:10101")))
        assertEquals("换成 a.wav，音量 0.50×", ruleDetail(ContentPatchEntry(target = "Audio:10101", fromFile = "a.wav", volume = 0.5f)))
        assertEquals("EditData", ruleDetail(ContentPatchEntry(action = "EditData", target = "Table:Cards")))
    }
}
