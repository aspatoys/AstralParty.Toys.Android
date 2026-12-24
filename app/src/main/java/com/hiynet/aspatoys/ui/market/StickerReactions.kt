package com.hiynet.aspatoys.ui.market

import androidx.compose.runtime.mutableStateMapOf
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerState
import com.hiynet.aspatoys.data.market.StickerTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 各条目的贴纸回应：先显示结果，再以服务端的答复为准。只在主线程上用。
 *
 * 服务端的接口是「点一次反转一次」，所以每次点击记的是**想要的结果**（贴上 / 取消），
 * 同一条目排队逐个发送；轮到时已经是想要的样子就不发，前一个失败也不会让后一个变成反向操作。
 *
 * @param load 批量读计数（一次最多 [StickerKind.MaxBatch] 个）。
 * @param toggle 反转一枚回应，返回该条目的最新计数。
 * @param onFailure 回滚之后给用户的说明。
 */
internal class StickerReactions(
    private val scope: CoroutineScope,
    private val load: suspend (StickerKind, List<String>) -> List<StickerState>,
    private val toggle: suspend (StickerTarget, String) -> StickerState,
    private val onFailure: (String) -> Unit,
) {
    private class Wish(val stickerId: String, val imageUrl: String, val mine: Boolean)

    private class Entry {
        /** 服务端最后一次给的结果；null 表示还没读到过。 */
        var confirmed: StickerState? = null
        val wishes = ArrayDeque<Wish>()

        /** 每次点击、每次服务端答复都加一；读计数的响应回来时对不上，就是旧数据，丢掉。 */
        var revision = 0
        var sending = false
        var loading = false
    }

    private val entries = mutableMapOf<StickerTarget, Entry>()
    private val jobs = mutableSetOf<Job>()
    private val shown = mutableStateMapOf<StickerTarget, StickerState>()

    /** 界面该显示的回应；还没读到时为 null。 */
    operator fun get(target: StickerTarget): StickerState? = shown[target]

    /** 换了市场地址或撤回同意：丢掉全部计数和没发完的请求。 */
    fun clear() {
        jobs.forEach { it.cancel() }
        jobs.clear()
        entries.clear()
        shown.clear()
    }

    /** 读一批条目的计数。读过的跳过，[force] 时重新读。失败不提示，保持原样。 */
    fun refresh(targets: Collection<StickerTarget>, force: Boolean = false) {
        targets.distinct()
            .filter { target -> entry(target).let { force || (it.confirmed == null && !it.loading) } }
            .groupBy { it.kind }
            .forEach { (kind, group) -> group.chunked(StickerKind.MaxBatch).forEach { read(kind, it) } }
    }

    private fun read(kind: StickerKind, targets: List<StickerTarget>) {
        val revisions = targets.associateWith { entry(it).apply { loading = true }.revision }
        track {
            try {
                val byTarget = load(kind, targets.map { it.id }).associateBy { StickerTarget(kind, it.id) }
                for (target in targets) {
                    val entry = entry(target)
                    if (entry.revision != revisions[target] || entry.wishes.isNotEmpty()) continue
                    entry.confirmed = byTarget[target] ?: StickerState(target.id)
                    publish(target, entry)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // 计数只是点缀，读不到就先不显示。
            } finally {
                targets.forEach { entries[it]?.loading = false }
            }
        }
    }

    /** 点一下：没贴过就贴上，贴过就取消。 */
    fun press(target: StickerTarget, stickerId: String, imageUrl: String) {
        val entry = entry(target)
        val mine = shown[target]?.mine(stickerId) ?: false
        entry.wishes += Wish(stickerId, imageUrl, !mine)
        entry.revision++
        publish(target, entry)
        if (entry.sending) return
        entry.sending = true
        track {
            send(target, entry)
            entry.sending = false
        }
    }

    private suspend fun send(target: StickerTarget, entry: Entry) {
        while (true) {
            val wish = entry.wishes.firstOrNull() ?: return
            try {
                // 还不知道自己贴过没有就反转，可能把以前贴的取消掉，所以先读一次。
                val known = entry.confirmed ?: readOne(target).also { entry.confirmed = it }
                if (known.mine(wish.stickerId) != wish.mine) {
                    entry.confirmed = toggle(target, wish.stickerId).orderedLike(shown[target])
                }
                entry.wishes.removeFirst()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                entry.wishes.clear()
                entry.revision++
                publish(target, entry)
                onFailure(failure.message ?: "没有贴上，请稍后再试。")
                // 超时的请求可能已经生效了，再读一次才知道真实结果；读不到就停在回滚后的样子。
                val actual = runCatching { readOne(target) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (actual != null) entry.confirmed = actual.orderedLike(shown[target])
            }
            entry.revision++
            publish(target, entry)
        }
    }

    private suspend fun readOne(target: StickerTarget): StickerState =
        load(target.kind, listOf(target.id)).firstOrNull() ?: StickerState(target.id)

    private fun publish(target: StickerTarget, entry: Entry) {
        // 换过市场地址之后，旧请求的收尾不能写进新市场的状态。
        if (entries[target] !== entry) return
        shown[target] = entry.wishes.fold(entry.confirmed ?: StickerState(target.id)) { state, wish ->
            state.with(wish.stickerId, wish.imageUrl, wish.mine)
        }
    }

    private fun entry(target: StickerTarget) = entries.getOrPut(target) { Entry() }

    private fun track(block: suspend () -> Unit) {
        jobs.removeAll { !it.isActive }
        jobs += scope.launch { block() }
    }
}
