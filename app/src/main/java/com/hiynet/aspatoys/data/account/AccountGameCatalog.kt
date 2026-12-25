package com.hiynet.aspatoys.data.account

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

/**
 * 「我的账号」本地打包素材与配表目录：
 * - 从 `assets/account/gamedata/` 下的 `.bin` 直接解析角色名、地图名、成就名、筹码、怪物、升级经验；
 * - 从 `assets/account/{characters,maps,avatars,relics}/` 下的 `.webp` 按需解码并 LRU 缓存缩略图。
 */
class AccountGameCatalog(context: Context) {
    private val assets = context.applicationContext.assets

    @Volatile
    private var loaded = false

    private val heroNames = mutableMapOf<Int, LocalizedText>()
    private val mapNames = mutableMapOf<Int, LocalizedText>()
    private val achieveNames = mutableMapOf<Int, LocalizedText>()
    private val relics = mutableMapOf<Int, RelicInfo>()
    private val monsters = mutableMapOf<Int, MonsterInfo>()
    private val levelNeedExp = mutableMapOf<Int, Int>()

    private val bitmapCache = object : LruCache<String, ImageBitmap>(10 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            ((value.width.toLong() * value.height.toLong() * 4L) / 1024L).toInt().coerceAtLeast(1)
    }

    private val avatarAssetIndex: Set<String> by lazy {
        runCatching { assets.list("account/avatars")?.toSet().orEmpty() }.getOrDefault(emptySet())
    }

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            parseCharacters()
            parseMaps()
            parseAchieves()
            parseRelics()
            parseMonsters()
            parsePlayerLevels()
            loaded = true
        }
    }

    fun heroName(heroId: Int, language: String = "zh-Hans"): String {
        ensureLoaded()
        return heroNames[heroId]?.pick(language)?.takeIf { it.isNotBlank() } ?: "角色 #$heroId"
    }

    fun mapName(mapId: Int, language: String = "zh-Hans"): String {
        ensureLoaded()
        return mapNames[mapId]?.pick(language)?.takeIf { it.isNotBlank() } ?: "地图 #$mapId"
    }

    fun achieveName(achieveId: Int, language: String = "zh-Hans"): String {
        ensureLoaded()
        return achieveNames[achieveId]?.pick(language)?.takeIf { it.isNotBlank() } ?: "成就 #$achieveId"
    }

    fun relicName(relicId: Int, language: String = "zh-Hans"): String {
        ensureLoaded()
        return relics[relicId]?.name?.pick(language)?.takeIf { it.isNotBlank() } ?: "筹码 #$relicId"
    }

    fun relicQuality(relicId: Int): RelicQuality {
        ensureLoaded()
        return relics[relicId]?.quality ?: RelicQuality.NONE
    }

    fun relicQualityLabel(relicId: Int, language: String = "zh-Hans"): String =
        relicQuality(relicId).label(language)

    fun monsterName(monsterId: Int, language: String = "zh-Hans"): String {
        ensureLoaded()
        return monsters[monsterId]?.name?.pick(language)?.takeIf { it.isNotBlank() } ?: "首领 #$monsterId"
    }

    fun isBossMonster(monsterId: Int): Boolean {
        ensureLoaded()
        return monsters[monsterId]?.isBoss == true
    }

    fun expNeedForLevel(level: Int): Int {
        ensureLoaded()
        return levelNeedExp[level] ?: 0
    }

    fun loadHeroAvatar(heroId: Int): ImageBitmap? {
        if (heroId <= 0) return null
        return loadAssetImage("account/characters/$heroId.webp", reqPx = 192)
    }

    fun loadMapThumb(mapId: Int): ImageBitmap? {
        if (mapId <= 0) return null
        return loadAssetImage("account/maps/$mapId.webp", reqPx = 320)
    }

    fun loadRelicIcon(relicId: Int): ImageBitmap? {
        if (relicId <= 0) return null
        return loadAssetImage("account/relics/$relicId.webp", reqPx = 96)
    }

    fun loadPlayerAvatar(headIcon: Int): ImageBitmap? {
        if (headIcon <= 0) return null
        val photoName = "UT_Item_PlayerPhoto_$headIcon.webp"
        if (photoName in avatarAssetIndex) {
            return loadAssetImage("account/avatars/$photoName", reqPx = 192)
        }
        val headshotName = "UT_AccountHeadShot_$headIcon.webp"
        if (headshotName in avatarAssetIndex) {
            return loadAssetImage("account/avatars/$headshotName", reqPx = 192)
        }
        return null
    }

    private fun loadAssetImage(assetPath: String, reqPx: Int): ImageBitmap? {
        synchronized(bitmapCache) { bitmapCache.get(assetPath) }?.let { return it }
        return runCatching {
            val bytes = assets.open(assetPath).use { it.readBytes() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= reqPx && bounds.outHeight / (sample * 2) >= reqPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()?.also { img ->
                synchronized(bitmapCache) { bitmapCache.put(assetPath, img) }
            }
        }.getOrNull()
    }

    private fun readAssetBytes(path: String): ByteArray? =
        runCatching { assets.open(path).use { it.readBytes() } }.getOrNull()

    private fun parseCharacters() {
        val strings = readAssetBytes("account/gamedata/STRCharacter.bin")?.let(::parseStringTable).orEmpty()
        val data = readAssetBytes("account/gamedata/Character.bin") ?: return
        parseCharacterTable(data, strings).forEach { (id, text) -> heroNames[id] = text }
    }

    private fun parseMaps() {
        val strings = readAssetBytes("account/gamedata/STRMap.bin")?.let(::parseStringTable).orEmpty()
        val data = readAssetBytes("account/gamedata/Map.bin") ?: return
        parseMapTable(data, strings).forEach { (id, text) -> mapNames[id] = text }
    }

    private fun parseAchieves() {
        val strings = readAssetBytes("account/gamedata/STRAchieve.bin")?.let(::parseStringTable).orEmpty()
        val data = readAssetBytes("account/gamedata/Achieve.bin") ?: return
        parseAchieveTable(data, strings).forEach { (id, text) -> achieveNames[id] = text }
    }

    private fun parseRelics() {
        val strings = readAssetBytes("account/gamedata/STRRelic.bin")?.let(::parseStringTable).orEmpty()
        val data = readAssetBytes("account/gamedata/Relic.bin") ?: return
        parseRelicTable(data, strings).forEach { (id, info) -> relics[id] = info }
    }

    private fun parseMonsters() {
        val strings = readAssetBytes("account/gamedata/STRMonster.bin")?.let(::parseStringTable).orEmpty()
        val data = readAssetBytes("account/gamedata/Monster.bin") ?: return
        parseMonsterTable(data, strings).forEach { (id, info) -> monsters[id] = info }
    }

    private fun parsePlayerLevels() {
        val data = readAssetBytes("account/gamedata/Player.bin") ?: return
        parsePlayerLevelTable(data).forEach { (lv, exp) -> levelNeedExp[lv] = exp }
    }

    enum class RelicQuality {
        NONE, BLUE, PURPLE, ORANGE;

        fun label(language: String = "zh-Hans"): String = when (this) {
            BLUE -> when {
                language.startsWith("en", ignoreCase = true) -> "Common"
                language.startsWith("ja", ignoreCase = true) -> "通常"
                else -> "普通"
            }
            PURPLE -> when {
                language.startsWith("en", ignoreCase = true) -> "Rare"
                language.startsWith("ja", ignoreCase = true) -> "レア"
                else -> "稀有"
            }
            ORANGE -> when {
                language.startsWith("en", ignoreCase = true) -> "Legendary"
                language.startsWith("ja", ignoreCase = true) -> "レジェンド"
                language.startsWith("zh-Hant", ignoreCase = true) -> "傳說"
                else -> "传说"
            }
            NONE -> ""
        }

        companion object {
            fun fromProto(code: Int): RelicQuality = when (code) {
                1 -> BLUE
                2 -> PURPLE
                3 -> ORANGE
                else -> NONE
            }
        }
    }

    data class RelicInfo(
        val id: Int,
        val name: LocalizedText,
        val quality: RelicQuality,
    )

    data class MonsterInfo(
        val id: Int,
        val name: LocalizedText,
        val isBoss: Boolean,
    )

    data class LocalizedText(
        val simplified: String,
        val english: String,
        val japanese: String,
        val traditional: String,
    ) {
        fun pick(language: String): String = when {
            language.startsWith("zh-Hant", ignoreCase = true) -> traditional.ifBlank { simplified }
            language.startsWith("en", ignoreCase = true) -> english.ifBlank { simplified }
            language.startsWith("ja", ignoreCase = true) -> japanese.ifBlank { simplified }
            else -> simplified.ifBlank { english }
        }
    }

    companion object {
        internal fun parseStringTable(bytes: ByteArray): Map<Int, LocalizedText> {
            val map = HashMap<Int, LocalizedText>(512)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val item = root.readSlice()
                    var id = 0
                    var simp = ""
                    var en = ""
                    var ja = ""
                    var trad = ""
                    while (item.hasNext()) {
                        val t = item.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> id = item.readFixed32()
                            f == 1 && w == ProtoReader.WIRE_VARINT -> id = item.readInt32()
                            f == 2 && w == ProtoReader.WIRE_LENGTH -> simp = item.readString()
                            f == 3 && w == ProtoReader.WIRE_LENGTH -> en = item.readString()
                            f == 4 && w == ProtoReader.WIRE_LENGTH -> ja = item.readString()
                            f == 5 && w == ProtoReader.WIRE_LENGTH -> trad = item.readString()
                            else -> item.skip(w)
                        }
                    }
                    if (id != 0) map[id] = LocalizedText(simp, en, ja, trad)
                } else {
                    root.skip(wt)
                }
            }
            return map
        }

        internal fun parseCharacterTable(bytes: ByteArray, strings: Map<Int, LocalizedText>): Map<Int, LocalizedText> {
            val map = HashMap<Int, LocalizedText>(64)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val info = root.readSlice()
                    var id = 0
                    var nameId = 0
                    var nickId = 0
                    while (info.hasNext()) {
                        val t = info.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> id = info.readFixed32()
                            f == 4 && w == ProtoReader.WIRE_32BIT -> nameId = info.readFixed32()
                            f == 5 && w == ProtoReader.WIRE_32BIT -> nickId = info.readFixed32()
                            else -> info.skip(w)
                        }
                    }
                    if (id > 0) {
                        val text = strings[nameId] ?: strings[nickId]
                        if (text != null) map[id] = text
                    }
                } else {
                    root.skip(wt)
                }
            }
            return map
        }

        internal fun parseMapTable(bytes: ByteArray, strings: Map<Int, LocalizedText>): Map<Int, LocalizedText> {
            val map = HashMap<Int, LocalizedText>(64)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val info = root.readSlice()
                    var id = 0
                    var nameId = 0
                    while (info.hasNext()) {
                        val t = info.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> id = info.readFixed32()
                            f == 2 && w == ProtoReader.WIRE_32BIT -> nameId = info.readFixed32()
                            else -> info.skip(w)
                        }
                    }
                    if (id > 0) {
                        strings[nameId]?.let { map[id] = it }
                    }
                } else {
                    root.skip(wt)
                }
            }
            return map
        }

        internal fun parseAchieveTable(bytes: ByteArray, strings: Map<Int, LocalizedText>): Map<Int, LocalizedText> {
            val map = HashMap<Int, LocalizedText>(256)
            val root = ProtoReader(bytes)
            fun parseEntry(slice: ProtoReader) {
                var id = 0
                var nameId = 0
                while (slice.hasNext()) {
                    val t = slice.nextTag() ?: break
                    val f = ProtoReader.fieldNumber(t)
                    val w = ProtoReader.wireType(t)
                    when {
                        f == 1 && w == ProtoReader.WIRE_32BIT -> id = slice.readFixed32()
                        f == 6 && w == ProtoReader.WIRE_32BIT -> nameId = slice.readFixed32()
                        else -> slice.skip(w)
                    }
                }
                if (id > 0) strings[nameId]?.let { map[id] = it }
            }
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                when {
                    field == 3 && wt == ProtoReader.WIRE_LENGTH -> parseEntry(root.readSlice())
                    field == 4 && wt == ProtoReader.WIRE_LENGTH -> {
                        val entry = root.readSlice()
                        while (entry.hasNext()) {
                            val t = entry.nextTag() ?: break
                            val f = ProtoReader.fieldNumber(t)
                            val w = ProtoReader.wireType(t)
                            if (f == 2 && w == ProtoReader.WIRE_LENGTH) parseEntry(entry.readSlice())
                            else entry.skip(w)
                        }
                    }
                    else -> root.skip(wt)
                }
            }
            return map
        }

        internal fun parsePlayerLevelTable(bytes: ByteArray): Map<Int, Int> {
            val map = HashMap<Int, Int>(128)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val lv = root.readSlice()
                    var level = 0
                    var needExp = 0
                    while (lv.hasNext()) {
                        val t = lv.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> level = lv.readFixed32()
                            f == 2 && w == ProtoReader.WIRE_32BIT -> needExp = lv.readFixed32()
                            else -> lv.skip(w)
                        }
                    }
                    if (level > 0 && needExp > 0) map[level] = needExp
                } else {
                    root.skip(wt)
                }
            }
            return map
        }

        internal fun parseRelicTable(bytes: ByteArray, strings: Map<Int, LocalizedText>): Map<Int, RelicInfo> {
            val map = HashMap<Int, RelicInfo>(128)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val info = root.readSlice()
                    var id = 0
                    var qualityCode = 0
                    var nameId = 0
                    while (info.hasNext()) {
                        val t = info.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> id = info.readFixed32()
                            f == 2 && w == ProtoReader.WIRE_VARINT -> qualityCode = info.readInt32()
                            f == 7 && w == ProtoReader.WIRE_32BIT -> nameId = info.readFixed32()
                            else -> info.skip(w)
                        }
                    }
                    if (id > 0) {
                        val text = strings[nameId] ?: LocalizedText("筹码 #$id", "Relic #$id", "チップ #$id", "籌碼 #$id")
                        map[id] = RelicInfo(id, text, RelicQuality.fromProto(qualityCode))
                    }
                } else {
                    root.skip(wt)
                }
            }
            return map
        }

        internal fun parseMonsterTable(bytes: ByteArray, strings: Map<Int, LocalizedText>): Map<Int, MonsterInfo> {
            val map = HashMap<Int, MonsterInfo>(128)
            val root = ProtoReader(bytes)
            while (root.hasNext()) {
                val tag = root.nextTag() ?: break
                val field = ProtoReader.fieldNumber(tag)
                val wt = ProtoReader.wireType(tag)
                if (field == 1 && wt == ProtoReader.WIRE_LENGTH) {
                    val info = root.readSlice()
                    var id = 0
                    var nameId = 0
                    var nickId = 0
                    var monsterType = 0
                    while (info.hasNext()) {
                        val t = info.nextTag() ?: break
                        val f = ProtoReader.fieldNumber(t)
                        val w = ProtoReader.wireType(t)
                        when {
                            f == 1 && w == ProtoReader.WIRE_32BIT -> id = info.readFixed32()
                            f == 3 && w == ProtoReader.WIRE_32BIT -> nameId = info.readFixed32()
                            f == 4 && w == ProtoReader.WIRE_32BIT -> nickId = info.readFixed32()
                            f == 10 && w == ProtoReader.WIRE_VARINT -> monsterType = info.readInt32()
                            else -> info.skip(w)
                        }
                    }
                    if (id > 0) {
                        val text = strings[nameId] ?: strings[nickId]
                            ?: LocalizedText("怪物 #$id", "Monster #$id", "モンスター #$id", "怪物 #$id")
                        map[id] = MonsterInfo(id, text, isBoss = monsterType == 2)
                    }
                } else {
                    root.skip(wt)
                }
            }
            return map
        }
    }
}
