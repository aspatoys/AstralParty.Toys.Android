package com.hiynet.aspatoys.installer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

class AddressablesCatalogTest {

    private fun intLe(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun buildSyntheticCatalog(assetKey: String, bundleFile: String, utf16Key: Boolean = false): ByteArray {
        val keyStream = ByteArrayOutputStream()
        val keyOffsets = mutableListOf<Int>()

        fun writeAscii(text: String) {
            keyOffsets += keyStream.size()
            keyStream.write(0)
            val bytes = text.toByteArray(Charsets.US_ASCII)
            keyStream.write(intLe(bytes.size))
            keyStream.write(bytes)
        }

        fun writeUtf16(text: String) {
            keyOffsets += keyStream.size()
            keyStream.write(1)
            val bytes = text.toByteArray(Charsets.UTF_16LE)
            keyStream.write(intLe(text.length))
            keyStream.write(bytes)
        }

        if (utf16Key) writeUtf16(assetKey) else writeAscii(assetKey)
        writeAscii(bundleFile)

        // Bucket 0 -> [entry 0]; Bucket 1 -> []
        val bucketStream = ByteArrayOutputStream().apply {
            write(intLe(2))
            write(intLe(keyOffsets[0])); write(intLe(1)); write(intLe(0))
            write(intLe(keyOffsets[1])); write(intLe(0))
        }

        // Entry 0: 7 ints, index [2] is dependency key index (= 1 -> bundleFile)
        val entryStream = ByteArrayOutputStream().apply {
            write(intLe(1))
            write(intLe(0))
            write(intLe(0))
            write(intLe(1)) // dependency index
            write(intLe(0))
            write(intLe(0))
            write(intLe(0))
            write(intLe(0))
        }

        val enc = Base64.getEncoder()
        val json = """
            {
              "m_BuildResultHash": "891618a66877e15376b3370b3165d77a",
              "m_KeyDataString": "${enc.encodeToString(keyStream.toByteArray())}",
              "m_BucketDataString": "${enc.encodeToString(bucketStream.toByteArray())}",
              "m_EntryDataString": "${enc.encodeToString(entryStream.toByteArray())}"
            }
        """.trimIndent()
        return json.toByteArray(Charsets.UTF_8)
    }

    @Test
    fun parsesRuntimeBundleHashFromAsciiAndUtf16Keys() {
        val expected = "f34d1f473cc7580b5d29def0211599a4"
        val asciiCatalog = AddressablesCatalog.parse(buildSyntheticCatalog("AstralParty.Runtime.dll", "$expected.bundle", utf16Key = false))
        assertEquals("891618a66877e15376b3370b3165d77a", asciiCatalog.buildResultHash)
        assertEquals(expected, asciiCatalog.bundleHashFor("AstralParty.Runtime.dll"))
        assertNull(asciiCatalog.bundleHashFor("Missing.dll"))

        val utf16Catalog = AddressablesCatalog.parse(buildSyntheticCatalog("AstralParty.Runtime.dll", "$expected.bundle", utf16Key = true))
        assertEquals(expected, utf16Catalog.bundleHashFor("AstralParty.Runtime.dll"))
    }

    @Test
    fun prioritizeCatalogBundlePromotesActiveHashOverNewerStaleCache() {
        val stale = "/sdcard/Android/data/com.feimo.astralparty/files/com.unity.addressables/AssetBundles/4da1f23c112208b0f8df2a1327b4e4ce/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/__data"
        val active = "/sdcard/Android/data/com.feimo.astralparty/files/com.unity.addressables/AssetBundles/4da1f23c112208b0f8df2a1327b4e4ce/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/__data"

        val ordered = LoaderInstaller.prioritizeCatalogBundle(
            candidates = listOf(stale, active),
            catalogHash = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
        )
        assertEquals(listOf(active, stale), ordered)
    }

    @Test
    fun prioritizeCatalogBundleFallsBackToCrossKeyMatchWhenOuterBundleKeyChanges() {
        val oldKey = "/sdcard/Android/data/com.feimo.astralparty/files/com.unity.addressables/AssetBundles/4da1f23c112208b0f8df2a1327b4e4ce/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/__data"
        val newKey = "/sdcard/Android/data/com.feimo.astralparty/files/com.unity.addressables/AssetBundles/11111111111111111111111111111111/cccccccccccccccccccccccccccccccc/__data"

        val ordered = LoaderInstaller.prioritizeCatalogBundle(
            candidates = listOf(oldKey),
            catalogHash = "cccccccccccccccccccccccccccccccc",
            crossKeyMatches = listOf(newKey),
        )
        assertEquals(listOf(newKey, oldKey), ordered)
    }

    @Test
    fun prioritizeCatalogBundleKeepsOriginalOrderWhenCatalogUnavailable() {
        val a = "/p/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/__data"
        val b = "/p/bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb/__data"
        assertEquals(listOf(a, b), LoaderInstaller.prioritizeCatalogBundle(listOf(a, b), null))
        assertEquals(listOf(a, b), LoaderInstaller.prioritizeCatalogBundle(listOf(a, b), "not-a-hash"))
    }
}
