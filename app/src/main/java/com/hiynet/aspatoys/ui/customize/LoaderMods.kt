package com.hiynet.aspatoys.ui.customize

import com.hiynet.aspatoys.data.AppContainer

/** 自定义页启停依赖模组：走模组页同一条启停路径（会顺带整理 enabled.json 与重复目录）。 */
object LoaderMods {
    fun setEnabled(container: AppContainer, modId: String, enabled: Boolean) {
        val entry = container.loader.scan().entries.firstOrNull { it.id.equals(modId, true) || it.name.equals(modId, true) }
            ?: error("没有找到模组 $modId。")
        if (entry.enabled != enabled) container.loader.setEnabled(entry, enabled)
    }
}
