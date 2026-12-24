package com.hiynet.aspatoys.ui.market

import com.hiynet.aspatoys.data.AppContainer
import com.hiynet.aspatoys.data.market.StickerKind
import com.hiynet.aspatoys.data.market.StickerTarget
import com.hiynet.aspatoys.data.settings.AppSettings
import com.hiynet.aspatoys.ui.FakeAppContext
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** 控制器接上本地假市场：同意之前不联网、身份始终同一个、换地址清空、断网用旧目录。 */
class StickerControllerTest {
    @get:Rule val temporary = TemporaryFolder()

    private val requests = CopyOnWriteArrayList<String>()
    private val voters = CopyOnWriteArrayList<String>()
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(main)
    private val target = StickerTarget(StickerKind.MOD, "FontMod")
    private lateinit var server: HttpServer
    private lateinit var settings: AppSettings
    private lateinit var baseUrl: String
    private var online = true
    private var consent = true

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests += "${exchange.requestMethod} ${exchange.requestURI.path}"
            exchange.requestHeaders.getFirst("x-forge-voter")?.let(voters::add)
            val sticker = """{"stickerId":"A","imageUrl":"/stickers/101/A.webp","groupId":"101","groupName":"帕露南","count":2,"reactedByMe":true}"""
            val body = when {
                !online -> ""
                exchange.requestURI.path == "/api/stickers" -> """{"items":[$sticker]}"""
                exchange.requestMethod == "POST" -> """{"modId":"FontMod","stickers":[$sticker]}"""
                else -> """{"items":[{"modId":"FontMod","stickers":[]}]}"""
            }.toByteArray()
            exchange.sendResponseHeaders(if (online) 200 else 503, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
        settings = AppSettings(FakeAppContext(temporary.root))
    }

    @After
    fun tearDown() {
        scope.cancel()
        main.close()
        server.stop(0)
    }

    private fun controller(): StickerController {
        val container = AppContainer(FakeAppContext(temporary.root), settings, AppSettings.Workspace(AppSettings.GamePackage, temporary.root.path))
        return StickerController(container, scope, { baseUrl }, { consent }, onFailure = {})
    }

    private fun <T> onMain(block: suspend () -> T): T = runBlocking { withContext(main) { block() } }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000L
        while (!onMain { ok() }) {
            check(System.nanoTime() < end) { "等不到：$what，已有请求 $requests" }
            Thread.sleep(10)
        }
    }

    @Test
    fun nothingIsSentBeforeTheDisclaimerIsAccepted() {
        consent = false
        val stickers = controller()
        onMain {
            stickers.refresh(listOf(target), force = true)
            stickers.press(target, "A", "/stickers/101/A.webp")
            stickers.openPicker(target)
            stickers.loadCatalog(retry = true)
            assertNull(stickers.image("/stickers/101/A.webp"))
            assertNull(stickers.picking)
        }
        Thread.sleep(150)
        assertEquals(emptyList<String>(), requests.toList())
        assertNull(settings.marketVoterIdOrNull)
    }

    @Test
    fun oneIdentityIsCreatedOnFirstUseAndKept() {
        val stickers = controller()
        onMain { stickers.refresh(listOf(target)) }
        waitFor("计数") { stickers.state(target) != null }
        onMain { stickers.press(target, "A", "/stickers/101/A.webp") }
        waitFor("答复") { stickers.state(target)?.total == 2 }
        val id = settings.marketVoterIdOrNull!!
        assertEquals(setOf(id), voters.toSet())
        assertEquals(id, settings.marketVoterId())
        assertTrue(Regex("[0-9a-f-]{36}").matches(id))
        assertEquals(listOf("A"), settings.recentStickers)
        assertEquals(1, requests.count { it == "POST /api/mod-stickers/FontMod/reactions" })
    }

    @Test
    fun catalogIsReadOncePerProcessAndFallsBackOffline() {
        val first = controller()
        onMain { first.openPicker(target) }
        waitFor("目录") { first.catalog != null && !first.catalogLoading }
        onMain { first.openPicker(target) }
        assertEquals(1, requests.count { it == "GET /api/stickers" })

        online = false
        val second = controller()
        onMain { second.openPicker(target) }
        waitFor("离线说明") { second.catalogError != null }
        assertEquals("帕露南", onMain { second.sticker("A")?.groupName })
    }

    @Test
    fun changingTheMarketDropsCountsAndCatalog() {
        val stickers = controller()
        onMain { stickers.refresh(listOf(target)) }
        waitFor("计数和目录") { stickers.state(target) != null && stickers.catalog != null }
        onMain { stickers.reset() }
        onMain {
            assertNull(stickers.state(target))
            assertNull(stickers.catalog)
            assertNull(stickers.picking)
        }
    }

    @Test
    fun recentAndFavoriteListsAreCappedAndStored() {
        consent = true
        val stickers = controller()
        onMain {
            repeat(230) { stickers.toggleFavorite("F$it") }
            stickers.toggleFavorite("F229")
        }
        assertEquals("F228", settings.favoriteStickers.first())
        assertEquals(199, settings.favoriteStickers.size)
        settings.recentStickers = List(40) { "R$it" }
        assertEquals(24, controller().recent.size)
        assertNotNull(stickers)
    }
}
