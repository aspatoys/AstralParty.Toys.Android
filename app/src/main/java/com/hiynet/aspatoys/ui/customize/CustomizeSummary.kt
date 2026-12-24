package com.hiynet.aspatoys.ui.customize

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.hiynet.aspatoys.data.background.HomeBackgroundRepository
import com.hiynet.aspatoys.data.custom.ModLocation
import com.hiynet.aspatoys.data.loader.ShizukuLoaderFs
import com.hiynet.aspatoys.data.resources.GameResourceMods
import com.hiynet.aspatoys.data.skinchance.SkinChanceRepository
import com.hiynet.aspatoys.installer.ShizukuShell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 首页各行右边的当前值；null 表示读不到，或者没什么可说的。 */
internal data class CustomizeSummary(val font: String? = null, val skins: String? = null, val resources: String? = null)

/** 每次回到首页（[atDirectory] 变成 true）时在后台重读；读完之前先显示上次的。 */
@Composable
internal fun rememberCustomizeSummary(root: String, gamePackage: String, loaderVersion: Int, atDirectory: Boolean): CustomizeSummary {
    val context = LocalContext.current.applicationContext
    val summary by produceState(CustomizeSummary(), root, gamePackage, loaderVersion, ShizukuShell.permissionVersion, atDirectory) {
        if (atDirectory) value = withContext(Dispatchers.IO) { readSummary(context, root, gamePackage) }
    }
    return summary
}

private fun readSummary(context: Context, root: String, gamePackage: String): CustomizeSummary {
    val fs = ShizukuLoaderFs()
    val resources = runCatching { GameResourceMods(context, gamePackage).packs().size }.getOrDefault(0)
    val connected = runCatching { fs.isAvailable() }.getOrDefault(false)
    return CustomizeSummary(
        font = if (connected) runCatching { fontLabel(GameFontPicker(context).current(root)) }.getOrNull() else null,
        skins = if (connected) runCatching { skinLabel(ModLocation.find(fs, root, SkinChanceRepository.ModId)) }.getOrNull() else null,
        resources = if (resources > 0) "$resources 个" else null,
    )
}

internal fun fontLabel(selection: GameFontPicker.Selection): String = when {
    !selection.installed -> NotInstalled
    selection.id == "default" -> "默认"
    selection.id == "theme" -> "跟随手机"
    else -> selection.label
}

internal fun skinLabel(mod: ModLocation): String = when {
    !mod.installed -> NotInstalled
    mod.enabled -> "已开启"
    else -> "已关闭"
}

internal fun homeBackgroundLabel(status: HomeBackgroundRepository.Status): String? = when {
    !status.loaderReady -> null
    !status.modInstalled -> NotInstalled
    status.mode == "video" -> "视频"
    status.mode == "image" -> "图片"
    status.mode == "none" -> "还没选"
    else -> "默认"
}

private const val NotInstalled = "未安装"
