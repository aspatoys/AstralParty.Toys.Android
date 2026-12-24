package com.hiynet.aspatoys.ui.account

import com.hiynet.aspatoys.data.account.AccountFriendEntry
import com.hiynet.aspatoys.data.account.FriendPresence
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountTextTest {

    private val friend = AccountFriendEntry(
        uid = 1, name = "小芬", note = "", level = 30, headIcon = 0, presence = FriendPresence.ONLINE,
        roomId = 0, playerCount = 0, offlineTimeSec = 0, guildId = 0,
    )

    @Test
    fun friendRowSaysOnlyWhatMatters() {
        assertEquals("Lv.30", friendDetail(friend))
        assertEquals("小芬，Lv.30", friendDetail(friend.copy(note = "同学")))
        assertEquals("Lv.30，房间里 3 人", friendDetail(friend.copy(presence = FriendPresence.ROOM, roomId = 8, playerCount = 3)))
        assertEquals("Lv.30", friendDetail(friend.copy(presence = FriendPresence.OFFLINE)))
        assertTrue(friendDetail(friend.copy(presence = FriendPresence.OFFLINE, offlineTimeSec = 1_700_000_000)).endsWith("离线"))
    }

    @Test
    fun shortTimeDropsTheCurrentYear() {
        val zone = ZoneId.of("Asia/Shanghai")
        val now = Instant.parse("2026-12-24T00:00:00Z")
        val time = Instant.parse("2026-12-18T03:33:00Z").epochSecond
        assertEquals("12月18日 11:33", accountTime(time, short = true, zone = zone, now = now))
        assertEquals("2026-12-18 11:33", accountTime(time, zone = zone, now = now))
        assertEquals("2025-01-01 08:00", accountTime(Instant.parse("2025-01-01T00:00:00Z").epochSecond, short = true, zone = zone, now = now))
        assertEquals("", accountTime(0, short = true))
    }

    @Test
    fun privacyIsOnePhrase() {
        assertEquals("生涯和战绩", publicLabel(career = true, matches = true))
        assertEquals("只有生涯", publicLabel(career = true, matches = false))
        assertEquals("只有战绩", publicLabel(career = false, matches = true))
        assertEquals("都不公开", publicLabel(career = false, matches = false))
    }
}
