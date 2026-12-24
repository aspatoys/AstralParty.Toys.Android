package com.hiynet.aspatoys.data.market

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

/** 贴纸的三类请求：地址、请求头、body 和错误。全部打在本地假市场上。 */
class StickerApiTest {
    private class Seen(val method: String, val uri: String, val voter: String?, val type: String?, val body: String)

    private val client = MarketClient("AstralParty Toys/test")
    private val seen = CopyOnWriteArrayList<Seen>()
    private lateinit var server: HttpServer
    private val baseUrl get() = "http://127.0.0.1:${server.address.port}"

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
    }

    @After
    fun tearDown() = server.stop(0)

    private fun answer(status: Int = 200, body: String = "", headers: Map<String, String> = emptyMap()) {
        server.createContext("/") { exchange: HttpExchange ->
            seen += Seen(
                exchange.requestMethod, exchange.requestURI.toString(), exchange.requestHeaders.getFirst("x-forge-voter"),
                exchange.requestHeaders.getFirst("Content-Type"), exchange.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            headers.forEach { (name, value) -> exchange.responseHeaders.add(name, value) }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }

    @Test
    fun `catalog is public and carries no identity`() {
        answer(body = """{"groups":[],"items":[{"stickerId":"A","imageUrl":"/stickers/101/A.webp"}],"total":1}""")
        assertTrue("\"A\"" in client.stickerCatalogJson("$baseUrl/"))
        assertEquals("GET", seen.single().method)
        assertEquals("/api/stickers", seen.single().uri)
        assertNull(seen.single().voter)
    }

    @Test
    fun `counts send ids and identity and parse the reply`() {
        answer(
            body = """{"items":[{"modId":"FontMod","reactionTotal":7,"stickers":[
                {"stickerId":"A","imageUrl":"/stickers/101/A.webp","count":5,"reactedByMe":true},
                {"stickerId":"B","imageUrl":"/stickers/101/B.webp","count":2,"reactedByMe":false},
                {"stickerId":"C","imageUrl":"/stickers/101/C.webp","count":0,"reactedByMe":false}]}]}""",
        )
        val state = client.stickerCounts(baseUrl, StickerKind.MOD, listOf(" FontMod ", "fontmod", "", "HandMod"), "voter-1").single()
        assertEquals("/api/mod-stickers?modIds=FontMod%2CHandMod", seen.single().uri)
        assertEquals("voter-1", seen.single().voter)
        assertEquals("FontMod", state.id)
        assertEquals(listOf("A", "B"), state.stickers.map { it.stickerId })
        assertEquals(7, state.total)
        assertTrue(state.mine("A"))
        assertFalse(state.mine("B"))
    }

    @Test
    fun `resources use their own path and field names`() {
        answer(body = """{"items":[{"resourceId":"Fox.Dynamic","stickers":[],"reactionTotal":0}]}""")
        assertEquals("Fox.Dynamic", client.stickerCounts(baseUrl, StickerKind.RESOURCE, listOf("Fox.Dynamic"), "v").single().id)
        assertEquals("/api/resource-stickers?resourceIds=Fox.Dynamic", seen.single().uri)
    }

    @Test
    fun `one batch never asks for more than a hundred`() {
        answer(body = """{"items":[]}""")
        client.stickerCounts(baseUrl, StickerKind.MOD, List(130) { "M$it" }, "v")
        assertEquals(100, seen.single().uri.substringAfter('=').split("%2C").size)
        assertTrue(client.stickerCounts(baseUrl, StickerKind.MOD, listOf(" "), "v").isEmpty())
        assertEquals(1, seen.size)
    }

    @Test
    fun `toggle posts the sticker as json`() {
        answer(body = """{"modId":"a b/c","stickers":[{"stickerId":"A\"1","imageUrl":"/stickers/1/A.webp","count":1,"reactedByMe":true}]}""")
        val state = client.toggleSticker(baseUrl, StickerKind.MOD, "a b/c", "A\"1", "voter-1")
        val request = seen.single()
        assertEquals("POST", request.method)
        assertEquals("/api/mod-stickers/a%20b%2Fc/reactions", request.uri)
        assertEquals("voter-1", request.voter)
        assertTrue(request.type.orEmpty().startsWith("application/json"))
        assertEquals("""{"stickerId":"A\"1"}""", request.body)
        assertTrue(state.mine("A\"1"))
    }

    @Test
    fun `failed toggle is sent once and explained in chinese`() {
        answer(status = 429)
        val failure = assertThrows(MarketException::class.java) { client.toggleSticker(baseUrl, StickerKind.RESOURCE, "R", "A", "secret-voter") }
        assertEquals("点得太快了，过一会儿再试。", failure.message)
        assertEquals(1, seen.size)
        assertEquals("/api/resource-stickers/R/reactions", seen.single().uri)
    }

    @Test
    fun `identity never follows a redirect to another host`() {
        val other = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val leaked = CopyOnWriteArrayList<String?>()
        other.createContext("/") { it.also { leaked += it.requestHeaders.getFirst("x-forge-voter") }.sendResponseHeaders(200, -1); it.close() }
        other.start()
        try {
            answer(status = 307, headers = mapOf("Location" to "http://127.0.0.1:${other.address.port}/steal"))
            assertThrows(MarketException::class.java) { client.toggleSticker(baseUrl, StickerKind.MOD, "M", "A", "secret-voter") }
            assertThrows(MarketException::class.java) { client.stickerCounts(baseUrl, StickerKind.MOD, listOf("M"), "secret-voter") }
            assertTrue(leaked.isEmpty())
        } finally {
            other.stop(0)
        }
    }

    @Test
    fun `post is not turned into a get by a redirect`() {
        answer(status = 302, headers = mapOf("Location" to "/elsewhere"))
        assertThrows(MarketException::class.java) { client.toggleSticker(baseUrl, StickerKind.MOD, "M", "A", "v") }
        assertEquals(1, seen.size)
    }

    @Test
    fun `garbage replies and dead servers become market errors without the identity`() {
        answer(body = "<html>oops</html>")
        val garbage = assertThrows(MarketException::class.java) { client.toggleSticker(baseUrl, StickerKind.MOD, "M", "A", "secret-voter") }
        assertFalse("secret-voter" in garbage.message.orEmpty())
        val dead = assertThrows(MarketException::class.java) { client.stickerCounts("http://127.0.0.1:1", StickerKind.MOD, listOf("M"), "secret-voter") }
        assertFalse("secret-voter" in dead.message.orEmpty())
    }
}
