package com.hiynet.aspatoys.ui.account

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.account.AccountGameCatalog
import com.hiynet.aspatoys.data.account.FriendPresence
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.theme.ToysShape
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PresencePill(presence: FriendPresence) {
    val scheme = MaterialTheme.colorScheme
    val (bg, fg) = when (presence) {
        FriendPresence.PLAYING -> scheme.primaryContainer to scheme.onPrimaryContainer
        FriendPresence.ROOM -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        FriendPresence.ONLINE, FriendPresence.UNKNOWN -> scheme.secondaryContainer to scheme.onSecondaryContainer
        FriendPresence.BUSY -> scheme.errorContainer to scheme.onErrorContainer
        FriendPresence.OFFLINE -> scheme.surfaceVariant to scheme.onSurfaceVariant
    }
    Pill(presence.label, bg, fg)
}

@Composable
internal fun HeroAvatarBox(heroId: Int, catalog: AccountGameCatalog, size: Dp) {
    val image by produceState<ImageBitmap?>(null, heroId) {
        value = withContext(Dispatchers.IO) { catalog.loadHeroAvatar(heroId) }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(ToysShape.Small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                if (heroId > 0) heroId.toString() else "?",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PlayerAvatarBox(headIcon: Int, fallback: String, catalog: AccountGameCatalog, size: Dp) {
    val image by produceState<ImageBitmap?>(null, headIcon) {
        value = withContext(Dispatchers.IO) { catalog.loadPlayerAvatar(headIcon) }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                fallback.take(1).ifBlank { "?" },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

@Composable
internal fun MapThumbBox(mapId: Int, catalog: AccountGameCatalog, width: Dp, height: Dp) {
    val image by produceState<ImageBitmap?>(null, mapId) {
        value = withContext(Dispatchers.IO) { catalog.loadMapThumb(mapId) }
    }
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(ToysShape.Small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                "#$mapId",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun RelicIconBox(relicId: Int, fallback: String, catalog: AccountGameCatalog, size: Dp) {
    val image by produceState<ImageBitmap?>(null, relicId) {
        value = withContext(Dispatchers.IO) { catalog.loadRelicIcon(relicId) }
    }
    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(
                bitmap = image!!,
                contentDescription = fallback,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                fallback.take(1).ifBlank { "?" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 一格数字：大号的值，小号的名称。值按位滚动。 */
@Composable
internal fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        RollingNumber(value, style = MaterialTheme.typography.titleLarge)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 展示的成就。 */
@Composable
internal fun Achievements(ids: List<Int>, catalog: AccountGameCatalog, language: String) {
    if (ids.isEmpty()) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ids.forEach { id ->
            Pill(catalog.achieveName(id, language), MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
        }
    }
}

private val FullTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault())
private val ThisYear = DateTimeFormatter.ofPattern("M月d日 HH:mm", Locale.getDefault())

/** 秒级时间戳 → 本地时间；没有时间时返回空串。[short] 用在一行放不下的地方，今年的不写年份。 */
internal fun accountTime(epochSec: Long, short: Boolean = false, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String {
    if (epochSec <= 0L) return ""
    return runCatching {
        val time = Instant.ofEpochSecond(epochSec).atZone(zone)
        (if (short && time.year == now.atZone(zone).year) ThisYear else FullTime).format(time)
    }.getOrDefault("")
}

internal fun percentText(value: Double): String = String.format(Locale.US, "%.1f%%", value)

internal fun formatCount(value: Int): String = NumberFormat.getIntegerInstance(Locale.US).format(value)
