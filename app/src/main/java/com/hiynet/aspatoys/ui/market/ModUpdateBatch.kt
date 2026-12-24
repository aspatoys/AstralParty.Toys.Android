package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.core.HttpCancelledException
import kotlinx.coroutines.CancellationException

/** 一批模组安装或更新的结果。[done] 是名称，[failed] 是名称和原因；[verb] 是「安装」或「更新」。 */
internal data class ModUpdateSummary(
    val done: List<String>,
    val failed: List<Pair<String, String>>,
    val cancelled: Boolean,
    val verb: String = "更新",
) {
    val success: Boolean get() = failed.isEmpty() && !cancelled

    fun text(): String {
        val problems = failed.joinToString("；") { (name, reason) -> "$name：${reason.trimEnd('。', '.', ' ')}" }
        val updated = if (done.isEmpty()) "没有写入加载器" else "已$verb ${done.size} 个"
        return when {
            cancelled -> "已取消，$updated。" + if (failed.isEmpty()) "" else "没完成的：$problems。"
            failed.isEmpty() -> (done.singleOrNull()?.let { "「$it」已$verb" } ?: "已$verb ${done.size} 个模组") + "。完全重启游戏后生效。"
            done.isEmpty() -> "没有完成。$problems。"
            else -> "$updated，${failed.size} 个没完成。$problems。"
        }
    }
}

/** 逐个安装或更新：一个没成不影响后面的，用户取消就停在当前这个。 */
internal suspend fun <T> updateEach(
    targets: List<T>,
    name: (T) -> String,
    verb: String = "更新",
    update: suspend (index: Int, target: T) -> Unit,
): ModUpdateSummary {
    val done = mutableListOf<String>()
    val failed = mutableListOf<Pair<String, String>>()
    targets.forEachIndexed { index, target ->
        try {
            update(index, target)
            done += name(target)
        } catch (_: HttpCancelledException) {
            return ModUpdateSummary(done, failed, cancelled = true, verb)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            failed += name(target) to (failure.message ?: failure::class.java.simpleName)
        }
    }
    return ModUpdateSummary(done, failed, cancelled = false, verb)
}
