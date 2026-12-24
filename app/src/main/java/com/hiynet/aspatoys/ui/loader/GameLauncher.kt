package com.hiynet.aspatoys.ui.loader

import android.content.Context
import android.content.Intent

/** 打开目标游戏。成功返回 null，否则返回给用户看的原因。 */
internal fun launchGame(context: Context, gamePackage: String, label: String): String? {
    val intent = context.packageManager.getLaunchIntentForPackage(gamePackage)
        ?: return "打不开「$label」：没有找到启动入口，可能没安装或被停用了。"
    return runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .exceptionOrNull()
        ?.let { "打不开「$label」：${it.message ?: it::class.java.simpleName}" }
}
