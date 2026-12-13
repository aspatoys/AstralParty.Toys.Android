package com.hiynet.aspatoys.ui.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerPrefixTest {
    @Test
    fun marketSupportsDefaultHttpAndNestedPaths() {
        for (url in listOf("", "  ", "http://127.0.0.1:8080", " https://example.org/api/ ")) {
            assertTrue(url, validServerPrefix(url, mirror = false))
        }
        assertFalse(validServerPrefix("example.org", mirror = false))
    }

    @Test
    fun mirrorsAllowBareHostsButRequireHttps() {
        for (url in listOf("example.org", "example.org:8443/path", "https://example.org/")) {
            assertTrue(url, validServerPrefix(url, mirror = true))
        }
        assertFalse(validServerPrefix("", mirror = true))
        assertFalse(validServerPrefix("http://example.org", mirror = true))
    }

    @Test
    fun rejectsMalformedOrNonAppendablePrefixes() {
        val invalid = listOf(
            "///", "https://", "https://bad host", "https://user@example.org",
            "https://example.org:65536", "https://example.org:0", "https://example.org:",
            "https://example.org/path?x=1", "https://example.org/#fragment",
        )
        for (url in invalid) {
            assertFalse(url, validServerPrefix(url, mirror = true))
            assertFalse(url, validServerPrefix(url, mirror = false))
        }
    }
}
