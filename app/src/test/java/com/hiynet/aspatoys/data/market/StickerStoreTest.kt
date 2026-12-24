package com.hiynet.aspatoys.data.market

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetSocketAddress

class StickerStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val client = MarketClient("AstralParty Toys/test")
    private val files = mutableMapOf<String, ByteArray>()
    private var requests = 0
    private lateinit var server: HttpServer
    private lateinit var store: StickerStore
    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"
    private val webp = "RIFF0000WEBPVP8 data".toByteArray()

    @Before
    fun setUp() {
        store = StickerStore(File(temp.root, "stickers"))
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests++
            val body = files[exchange.requestURI.path]
            exchange.sendResponseHeaders(if (body == null) 404 else 200, body?.size?.toLong() ?: -1)
            exchange.responseBody.use { if (body != null) it.write(body) }
        }
        server.start()
    }

    @After
    fun tearDown() = server.stop(0)

    @Test
    fun `only plain sticker paths are accepted`() {
        assertEquals("101/A_1.webp", StickerStore.relativePath("/stickers/101/A_1.webp"))
        assertEquals("101/A.webp", StickerStore.relativePath("stickers/101/A.webp?v=2"))
        assertEquals("101/A.webp", StickerStore.relativePath("https://forge.hiynet.com/stickers/101/A.webp"))
        for (bad in listOf(
            "", "/covers/a.webp", "/stickers/", "/stickers/101/A.png", "/stickers/../A.webp", "/stickers/101/../../A.webp",
            "/stickers/%2e%2e/A.webp", "/stickers/101/..%2F..%2Fx.webp", "/stickers/101/a%5Cb.webp", "/stickers/101//A.webp",
            "/stickers/C:/A.webp", "/stickers/101/a%00.webp", "/stickers/.../A.webp", "/stickers/101/%zz.webp",
        )) assertNull(bad, StickerStore.relativePath(bad))
        assertNull(store.fileFor(baseUrl, "/stickers/101/..%2f..%2f..%2fA.webp"))
    }

    @Test
    fun `images are downloaded once and kept`() {
        files["/stickers/101/A.webp"] = webp
        assertNull(store.cached(baseUrl, "/stickers/101/A.webp"))
        val file = store.ensure(client, baseUrl, "/stickers/101/A.webp")!!
        assertTrue(webp.contentEquals(file.readBytes()))
        assertEquals(file, store.ensure(client, baseUrl, "/stickers/101/A.webp"))
        assertEquals(1, requests)
        assertEquals(listOf("A.webp"), file.parentFile!!.list()!!.toList())
    }

    @Test
    fun `wrong format and oversized files are refused and can be retried`() {
        val url = "/stickers/101/A.webp"
        files[url] = "<html>502</html>".toByteArray()
        assertNull(store.ensure(client, baseUrl, url))
        files[url] = webp + ByteArray(MarketClient.MaxStickerBytes)
        assertNull(store.ensure(client, baseUrl, url))
        assertFalse(store.fileFor(baseUrl, url)!!.exists())
        files[url] = webp
        assertNotNull(store.ensure(client, baseUrl, url))
    }

    @Test
    fun `catalog survives going offline but never crosses markets`() {
        files["/api/stickers"] = """{"items":[
            {"stickerId":"B","imageUrl":"/stickers/2/B.webp","groupId":"2","groupName":"芬妮","kind":"animated","sortIndex":1},
            {"stickerId":"A","imageUrl":"/stickers/1/A.webp","groupId":"1","groupName":"帕露南","kind":"static","sortIndex":0}]}""".toByteArray()
        assertEquals(listOf("A", "B"), store.fetchCatalog(client, baseUrl).items.map { it.id })
        files.clear()
        assertThrows(MarketException::class.java) { store.fetchCatalog(client, baseUrl) }
        val cached = store.cachedCatalog("$baseUrl/")!!
        assertEquals(listOf("帕露南", "芬妮"), cached.groups.map { it.name })
        assertTrue(cached.byId.getValue("B").animated)
        assertNull(store.cachedCatalog("https://other.example"))
        assertNotEquals(store.fileFor(baseUrl, "/stickers/1/A.webp"), store.fileFor("https://other.example", "/stickers/1/A.webp"))
    }

    @Test
    fun `an empty or broken reply does not replace the saved catalog`() {
        files["/api/stickers"] = """{"items":[{"stickerId":"A","imageUrl":"/stickers/1/A.webp"}]}""".toByteArray()
        store.fetchCatalog(client, baseUrl)
        files["/api/stickers"] = """{"items":[]}""".toByteArray()
        assertThrows(MarketException::class.java) { store.fetchCatalog(client, baseUrl) }
        assertEquals("A", store.cachedCatalog(baseUrl)!!.items.single().id)
    }
}
