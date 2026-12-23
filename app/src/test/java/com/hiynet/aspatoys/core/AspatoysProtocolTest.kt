package com.hiynet.aspatoys.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `aspatoys://` 协议解析、生成与来源标识单元测试（与桌面端口径一致）。 */
class AspatoysProtocolTest {

    @Test
    fun `parseInstallMod accepts expected forms`() {
        val cases = listOf(
            Triple("aspatoys://install-mod?id=HandViewerMod", "HandViewerMod", null),
            Triple("aspatoys://install-mod?id=HandViewerMod&version=1.2.0", "HandViewerMod", "1.2.0"),
            Triple("aspatoys://install-mod?id=HandViewerMod&version=1.0.0-beta.1", "HandViewerMod", "1.0.0-beta.1"),
            Triple("aspatoys://install-mod?id=HandViewerMod&version=1.0.0+build.5", "HandViewerMod", "1.0.0+build.5"),
            Triple("ASPATOYS://INSTALL-MOD?ID=HandViewerMod&VERSION=2", "HandViewerMod", "2"),
            Triple("aspatoys://install-mod/HandViewerMod?version=1.2.0", "HandViewerMod", "1.2.0"),
            Triple("aspatoys://install/HandViewerMod", "HandViewerMod", null),
            Triple("aspatoys://install?id=HandViewerMod", "HandViewerMod", null),
            Triple("aspatoys:///install-mod?id=HandViewerMod&version=1.2.0", "HandViewerMod", "1.2.0"),
            Triple("aspatoys:///install-mod/HandViewerMod", "HandViewerMod", null),
        )

        for ((input, expectedId, expectedVersion) in cases) {
            val parsed = AspatoysProtocol.parseInstallMod(input)
            assertEquals("input=$input", AspatoysLink.InstallMod(expectedId, expectedVersion), parsed)
            assertEquals("parse($input)", parsed, AspatoysProtocol.parse(input))
        }
    }

    @Test
    fun `parseInstallMod rejects invalid links`() {
        val invalid = listOf(
            null,
            "",
            "https://example.com/?id=HandViewerMod",
            "aspatoys://open?id=HandViewerMod",
            "aspatoys://install-mod",
            "aspatoys://install-mod?id=",
            "aspatoys://install-mod?id=.",
            "aspatoys://install-mod?id=..",
            "aspatoys://install-mod?id=../evil",
            "aspatoys://install-mod?id=a/b",
            "aspatoys://install-mod?id=a%2Fb",
            "aspatoys://install-mod?id=a\\b",
            "aspatoys://install-mod?id=My%20Mod",
            "aspatoys://install-mod?id=HandViewerMod&version=",
            "aspatoys://install-mod?id=HandViewerMod&version=1.2.0/evil",
            "aspatoys://install-mod?id=" + "a".repeat(129),
            "aspatoys://install-mod?id=HandViewerMod&version=" + "1".repeat(65),
            "aspatoys://install-mod:8080?id=HandViewerMod",
            "aspatoys://user@install-mod?id=HandViewerMod",
            "aspatoys://bad_host/install-mod?id=HandViewerMod",
            "aspatoys:install-mod?id=HandViewerMod",
            "aspatoys://install-mod?id=bad%ZZ",
        )

        for (input in invalid) {
            assertNull("expected null for $input", AspatoysProtocol.parseInstallMod(input))
        }
    }

    @Test
    fun `parseInstallResource accepts expected forms`() {
        val cases = listOf(
            Triple("aspatoys://install-resource?id=sakura_cards", "sakura_cards", null),
            Triple("aspatoys://install-resource?id=sakura_cards&version=1.2.0", "sakura_cards", "1.2.0"),
            Triple("ASPATOYS://INSTALL-RESOURCE?id=sakura.skin-v2&version=2.0.0-beta.1", "sakura.skin-v2", "2.0.0-beta.1"),
            Triple("aspatoys://install-resource/sakura_cards?version=1.2.0", "sakura_cards", "1.2.0"),
            Triple("aspatoys:///install-resource?id=sakura_cards", "sakura_cards", null),
            Triple("aspatoys:///install-resource/sakura_cards?version=1.2.0", "sakura_cards", "1.2.0"),
        )

        for ((input, expectedId, expectedVersion) in cases) {
            val parsed = AspatoysProtocol.parseInstallResource(input)
            assertEquals("input=$input", AspatoysLink.InstallResource(expectedId, expectedVersion), parsed)
            assertEquals("parse($input)", parsed, AspatoysProtocol.parse(input))
        }
    }

    @Test
    fun `parseInstallResource rejects invalid links`() {
        val invalid = listOf(
            null,
            "",
            "aspatoys://install-resource",
            "aspatoys://install-resource?id=",
            "aspatoys://install-resource?id=.hidden",
            "aspatoys://install-resource?id=..",
            "aspatoys://install-resource?id=../evil",
            "aspatoys://install-resource?id=a/b",
            "aspatoys://install-resource?id=ok&version=1.0/evil",
            "aspatoys://install-resource?id=" + "r".repeat(65),
            "aspatoys://install/sakura_cards",
        )

        for (input in invalid) {
            assertNull("expected null for $input", AspatoysProtocol.parseInstallResource(input))
        }
    }

    @Test
    fun `parse returns Invalid for malformed aspatoys urls and null for other schemes`() {
        assertNull(AspatoysProtocol.parse(null))
        assertNull(AspatoysProtocol.parse(""))
        assertNull(AspatoysProtocol.parse("https://forge.hiynet.com/mods/HandViewerMod"))
        assertNull(AspatoysProtocol.parse("aspatoys:"))

        val malformed = listOf(
            "aspatoys://open?id=HandViewerMod",
            "aspatoys://install-mod?id=a\\b",
            "aspatoys://install-resource?id=.hidden",
            "aspatoys://install-mod?id=HandViewerMod&version=",
            "aspatoys:install-mod?id=HandViewerMod",
        )
        for (url in malformed) {
            assertEquals("expected Invalid for $url", AspatoysLink.Invalid(url), AspatoysProtocol.parse(url))
        }
    }

    @Test
    fun `buildInstall urls round-trip through parser`() {
        val modUrl = AspatoysProtocol.buildInstallModUrl("HandViewerMod", "1.2.0")
        assertEquals("aspatoys://install-mod?id=HandViewerMod&version=1.2.0", modUrl)
        assertEquals(AspatoysLink.InstallMod("HandViewerMod", "1.2.0"), AspatoysProtocol.parse(modUrl))
        assertEquals("aspatoys://install-mod?id=HandViewerMod", AspatoysProtocol.buildInstallModUrl("HandViewerMod"))

        val modWithPlus = AspatoysProtocol.buildInstallModUrl("HandViewerMod", "1.0.0+build1")
        assertEquals("aspatoys://install-mod?id=HandViewerMod&version=1.0.0%2Bbuild1", modWithPlus)
        assertEquals(AspatoysLink.InstallMod("HandViewerMod", "1.0.0+build1"), AspatoysProtocol.parse(modWithPlus))

        val resUrl = AspatoysProtocol.buildInstallResourceUrl("sakura_cards", "1.2.0")
        assertEquals("aspatoys://install-resource?id=sakura_cards&version=1.2.0", resUrl)
        assertEquals(AspatoysLink.InstallResource("sakura_cards", "1.2.0"), AspatoysProtocol.parse(resUrl))
        assertEquals("aspatoys://install-resource?id=sakura_cards", AspatoysProtocol.buildInstallResourceUrl("sakura_cards"))
    }

    @Test
    fun `isProtocolUrl only matches aspatoys scheme`() {
        assertTrue(AspatoysProtocol.isProtocolUrl("aspatoys://install-mod?id=x"))
        assertTrue(AspatoysProtocol.isProtocolUrl("ASPATOYS://install-resource?id=x"))
        assertTrue(AspatoysProtocol.isProtocolUrl("aspatoys://install-mod?id=a\\b"))
        assertFalse(AspatoysProtocol.isProtocolUrl("https://example.com/"))
        assertFalse(AspatoysProtocol.isProtocolUrl("C:\\Game\\replay.apr"))
        assertFalse(AspatoysProtocol.isProtocolUrl("aspatoys:"))
        assertFalse(AspatoysProtocol.isProtocolUrl(null))
    }

    @Test
    fun `withInternalOrigin tags external http urls and leaves ineligible urls alone`() {
        assertEquals(
            "https://github.com/higashitaniyume/AstralParty.Toys?from=app.aspatoys.hiynet.localhost",
            AspatoysProtocol.withInternalOrigin("https://github.com/higashitaniyume/AstralParty.Toys"),
        )
        assertEquals(
            "https://wiki.biligame.com/starengine/%E9%A6%96%E9%A1%B5?from=app.aspatoys.hiynet.localhost",
            AspatoysProtocol.withInternalOrigin("https://wiki.biligame.com/starengine/%E9%A6%96%E9%A1%B5"),
        )
        assertEquals(
            "https://example.com/page?a=1&from=app.aspatoys.hiynet.localhost#part",
            AspatoysProtocol.withInternalOrigin("https://example.com/page?a=1#part"),
        )
        assertEquals(
            "https://qm.qq.com/cgi-bin/qm/qr?k=abc123&jump_from=webapi&authKey=xyz&from=app.aspatoys.hiynet.localhost",
            AspatoysProtocol.withInternalOrigin("https://qm.qq.com/cgi-bin/qm/qr?k=abc123&jump_from=webapi&authKey=xyz"),
        )

        val unchanged = listOf(
            "https://example.com/?from=other.example",
            "https://app.aspatoys.hiynet.localhost/index.html",
            "steam://rungameid/2622000",
            "taptap://taptap.com/app?app_id=524022",
            "",
            null,
        )
        for (input in unchanged) {
            assertEquals(input, AspatoysProtocol.withInternalOrigin(input))
        }
    }
}
