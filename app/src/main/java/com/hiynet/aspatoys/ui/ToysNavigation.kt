package com.hiynet.aspatoys.ui

import androidx.compose.runtime.saveable.listSaver
import com.hiynet.aspatoys.ui.market.MarketNavigation

/**
 * 顶层导航状态：当前页，以及从哪一页跳进「我的账号」、加载器页和市场详情。
 *
 * 只有页面里的跳转才记来处；用底栏 / 侧栏切换、或者被外部链接带走时一律清掉。
 * 几个来处可以叠着用：设置 → 我的账号 → 市场详情，关掉详情回到账号，再返回回到设置。
 */
internal data class ToysNavigation(
    val destination: Destination = Destination.OVERVIEW,
    val accountOrigin: Destination? = null,
    val detailOrigin: Destination? = null,
    /** 从其他页打开的模组详情；界面被系统重建后据此重新打开。 */
    val detailModId: String? = null,
    val loaderOrigin: Destination? = null,
) {
    /** 主动切换到某一页。 */
    fun select(target: Destination): ToysNavigation = ToysNavigation(target)

    fun openAccount(): ToysNavigation =
        if (destination == Destination.ACCOUNT) this
        else ToysNavigation(Destination.ACCOUNT, accountOrigin = destination)

    fun openLoader(): ToysNavigation =
        if (destination == Destination.LOADER) this
        else copy(destination = Destination.LOADER, loaderOrigin = destination)

    /** 下载源只从加载器页进来，返回也只回那里，所以不用另记来处。 */
    fun openSources(): ToysNavigation = copy(destination = Destination.SOURCES)

    fun openMarketDetail(modId: String): ToysNavigation =
        if (destination == Destination.MARKET) ToysNavigation(Destination.MARKET)
        else copy(destination = Destination.MARKET, detailOrigin = destination, detailModId = modId)

    fun onMarket(event: MarketNavigation): ToysNavigation = when {
        destination != Destination.MARKET -> this
        event == MarketNavigation.DETAIL_CLOSED && detailOrigin != null -> leaveDetail(detailOrigin)
        // 用户已经在市场里逛起来了，关掉后面的详情就留在市场。
        event == MarketNavigation.BROWSED -> ToysNavigation(Destination.MARKET)
        else -> this
    }

    /** 页面返回按钮与系统返回；没有来处就回概览。 */
    fun back(): ToysNavigation = when {
        destination == Destination.SOURCES -> leaveSources()
        destination == Destination.LOADER && loaderOrigin != null -> leaveLoader(loaderOrigin)
        destination == Destination.ACCOUNT && accountOrigin != null -> ToysNavigation(accountOrigin)
        destination == Destination.MARKET && detailOrigin != null -> leaveDetail(detailOrigin)
        else -> ToysNavigation()
    }

    /** 回来时还要用到的页面，它们的子页和滚动位置需要留着。 */
    val origins: Set<Destination> get() = setOfNotNull(accountOrigin, detailOrigin, loaderOrigin, Destination.LOADER.takeIf { destination == Destination.SOURCES })

    /** 底栏该高亮哪一项：不在底栏里的页面算在来处名下，没有来处就算概览。 */
    val tab: Destination
        get() = when (destination) {
            Destination.SOURCES -> leaveSources().tab
            Destination.LOADER -> loaderOrigin?.let { leaveLoader(it).tab } ?: Destination.OVERVIEW
            Destination.ACCOUNT -> accountOrigin ?: Destination.OVERVIEW
            else -> destination
        }

    private fun leaveSources() = copy(destination = Destination.LOADER)

    private fun leaveLoader(origin: Destination) = copy(destination = origin, loaderOrigin = null)

    private fun leaveDetail(origin: Destination) =
        copy(destination = origin, detailOrigin = null, detailModId = null)

    companion object {
        val Saver = listSaver<ToysNavigation, String?>(
            save = { listOf(it.destination.name, it.accountOrigin?.name, it.detailOrigin?.name, it.detailModId, it.loaderOrigin?.name) },
            restore = { saved ->
                fun page(index: Int) = saved.getOrNull(index)?.let(Destination::valueOf)
                ToysNavigation(page(0) ?: Destination.OVERVIEW, page(1), page(2), saved.getOrNull(3), page(4))
            },
        )
    }
}
