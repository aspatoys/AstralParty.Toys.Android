package com.hiynet.aspatoys.ui.account

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.account.AccountFriendEntry
import com.hiynet.aspatoys.data.account.AccountGameCatalog
import com.hiynet.aspatoys.data.account.AccountMatchPlayer
import com.hiynet.aspatoys.data.account.AccountMatchSummary
import com.hiynet.aspatoys.data.account.AccountModeNames
import com.hiynet.aspatoys.data.account.AccountOverview
import com.hiynet.aspatoys.data.account.AccountRoleEntry
import com.hiynet.aspatoys.data.account.FriendPresence
import com.hiynet.aspatoys.data.account.PlayerLookupResult
import com.hiynet.aspatoys.ui.components.InfoLine
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysFilterToggle
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysLazyRow
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysRowText
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.lazyGridPanel
import com.hiynet.aspatoys.ui.components.rememberPageInsets
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPanel
import kotlin.math.roundToInt

/** 连上之后的数据页：上面是自己的档案，下面按分类看角色、好友、战绩，或者查别的玩家。 */
@Composable
internal fun AccountData(
    controller: AccountController,
    overview: AccountOverview,
    onBack: (() -> Unit)?,
    bottomInset: Dp,
    menu: List<ToysMenuItem>,
) {
    val catalog = controller.catalog
    val language = controller.language
    val reducedMotion = rememberReducedMotion()
    val insets = rememberPageInsets(bottomInset)
    val grid = rememberLazyGridState()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 680.dp
        val columns = ((maxWidth - 32.dp) / 80.dp).toInt().coerceIn(3, 12)
        val line: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        val motion: @Composable LazyGridItemScope.() -> Modifier = { if (reducedMotion) Modifier else Modifier.animateItem() }

        val roles = remember(overview.roles, controller.roleQuery, controller.onlyPlayedRoles, language) {
            val query = controller.roleQuery.trim()
            overview.roles.filter { role ->
                (!controller.onlyPlayedRoles || role.fightCount > 0) &&
                    (query.isEmpty() || catalog.heroName(role.heroId, language).contains(query, ignoreCase = true) || role.heroId.toString().contains(query))
            }
        }
        val friends = remember(controller.friends, controller.friendQuery, controller.onlyOnlineFriends) {
            val query = controller.friendQuery.trim()
            controller.friends.filter { friend ->
                (!controller.onlyOnlineFriends || friend.presence != FriendPresence.OFFLINE) &&
                    (query.isEmpty() || friend.name.contains(query, true) || friend.note.contains(query, true) || friend.uid.toString().contains(query))
            }
        }
        val lookup = controller.lookupResult
        val matches = when (controller.activeTab) {
            AccountController.Tab.MATCHES -> overview.recentMatches
            AccountController.Tab.LOOKUP -> lookup?.recentMatches.orEmpty()
            else -> emptyList()
        }
        // 好友和战绩一行一行连在一起，画成同一块面板。
        val panel = when (controller.activeTab) {
            AccountController.Tab.FRIENDS -> friends.map { "friend:${it.uid}" }
            else -> matches.map { "match:${it.stableKey}" }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            state = grid,
            modifier = Modifier.fillMaxSize().padding(bottom = insets.viewport).lazyGridPanel(grid, panel),
            contentPadding = insets.listPadding(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = line, key = "header") {
                Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    ToysTopBar("我的账号", onBack = onBack) {
                        ToysPillButton(if (controller.connecting) "同步中…" else "同步", controller::connect, enabled = !controller.connecting && !controller.scanning, tonal = false)
                        MoreMenu(menu, modifier = Modifier.offset(x = 12.dp))
                    }
                    controller.statusError?.let { MessageBanner(it) }
                    if (wide) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Box(Modifier.weight(1f)) { Profile(overview, catalog, reducedMotion) }
                        Box(Modifier.weight(1f)) { Career(overview, catalog, language) }
                    } else {
                        Profile(overview, catalog, reducedMotion)
                        Career(overview, catalog, language)
                    }
                    SlidingPillSegmentedRow(
                        options = AccountController.Tab.entries,
                        selected = controller.activeTab,
                        onSelect = { controller.activeTab = it },
                        modifier = Modifier.fillMaxWidth(),
                    ) { tab, _ -> Text(tab.label, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                }
            }

            when (controller.activeTab) {
                AccountController.Tab.ROLES -> {
                    item(span = line, key = "roles-filter") {
                        FilterBlock(
                            controller.roleQuery, { controller.roleQuery = it }, "搜索角色",
                            hint = if (roles.isEmpty()) "没有找到，换个条件试试。" else "${roles.size} 个角色",
                        ) { ToysFilterToggle("只看用过的", controller.onlyPlayedRoles) { controller.onlyPlayedRoles = it } }
                    }
                    // 单卡稳定身份让筛选后跨行的角色也能回到正确的位置。
                    items(roles, key = { "role:${it.heroId}" }) { role -> RoleCard(role, catalog, language, motion().padding(bottom = 8.dp)) }
                }

                AccountController.Tab.FRIENDS -> {
                    item(span = line, key = "friends-filter") {
                        FilterBlock(
                            controller.friendQuery, { controller.friendQuery = it }, "搜索昵称、备注或 UID",
                            hint = when {
                                controller.friendsError != null -> controller.friendsError.orEmpty()
                                controller.friendsLoading -> "正在读取…"
                                controller.friends.isEmpty() -> "还没有好友。"
                                friends.isEmpty() -> "没有找到，换个条件试试。"
                                else -> "${friends.size} 位好友，点开看档案"
                            },
                        ) {
                            ToysFilterToggle("只看在线", controller.onlyOnlineFriends) { controller.onlyOnlineFriends = it }
                            ToysPillButton("刷新", { controller.loadFriends(force = false) }, enabled = !controller.friendsLoading, tonal = false)
                        }
                    }
                    items(friends, span = { line() }, key = { "friend:${it.uid}" }) { friend ->
                        FriendRow(friend, catalog, { controller.lookupPlayer(friend.uid.toString()) }, motion())
                    }
                }

                AccountController.Tab.MATCHES -> if (matches.isEmpty()) item(span = line, key = "matches-empty") {
                    ToysGroup { ToysRow("还没有近期战绩") }
                }

                AccountController.Tab.LOOKUP -> {
                    item(span = line, key = "lookup-field") { LookupField(controller) }
                    if (lookup != null) item(span = line, key = "lookup-result") {
                        PlayerCard(lookup, catalog, language, motion().padding(bottom = 16.dp))
                    }
                }
            }

            items(matches, span = { line() }, key = { "match:${it.stableKey}" }) { match ->
                val expanded = controller.expandedMatchKey == match.stableKey
                val owner = if (controller.activeTab == AccountController.Tab.LOOKUP) lookup?.uid ?: overview.uid else overview.uid
                MatchRow(
                    match = match,
                    mapId = match.mapId ?: controller.replayMapIds[match.replayId],
                    ownerUid = owner,
                    expanded = expanded,
                    loading = controller.matchDetailLoadingKey == match.stableKey,
                    error = if (expanded) controller.matchDetailError else null,
                    players = controller.matchDetails[match.stableKey],
                    catalog = catalog,
                    language = language,
                    onToggle = { controller.toggleMatchDetail(owner, match) },
                    onLookupPlayer = { controller.lookupPlayer(it.toString()) },
                    modifier = motion(),
                )
            }
        }
    }
}

/** 搜索框、几个筛选按钮和一句数量说明。 */
@Composable
private fun FilterBlock(query: String, onQuery: (String) -> Unit, placeholder: String, hint: String, filters: @Composable RowScope.() -> Unit) {
    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ToysSearchField(query, onQuery, placeholder)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                hint,
                Modifier.weight(1f).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            filters()
        }
    }
}

// ============================== 自己的档案 ==============================

@Composable
private fun Profile(overview: AccountOverview, catalog: AccountGameCatalog, reducedMotion: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().toysPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HeroAvatarBox(heroId = overview.useHeroId, catalog = catalog, size = 56.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(overview.nick, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${AccountModeNames.regionLabel(overview.region)}，UID ${overview.uid}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            RollingNumber("Lv.${overview.level}", style = MaterialTheme.typography.titleMedium, color = scheme.primary)
        }
        if (overview.expNeed > 0) {
            val fraction by animateFloatAsState(
                (overview.exp.toFloat() / overview.expNeed).coerceIn(0f, 1f),
                if (reducedMotion) snap() else MotionSprings.Smooth.spec(),
                label = "account-exp",
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth().height(6.dp).clip(ToysShape.Full))
                RollingNumber("升级还差 ${(overview.expNeed - overview.exp).coerceAtLeast(0)} 经验", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

/** 生涯：先给四个最常看的数字，其余收起来。 */
@Composable
private fun Career(overview: AccountOverview, catalog: AccountGameCatalog, language: String) {
    var more by rememberSaveable { mutableStateOf(false) }
    ToysGroup {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 12.dp)) {
            Metric("对局", "${overview.fightCount}", Modifier.weight(1f))
            Metric("胜场", "${overview.winCount}", Modifier.weight(1f))
            Metric("胜率", percentText(overview.winRatePercent), Modifier.weight(1f))
            Metric("获赞", "${overview.praiseNum}", Modifier.weight(1f))
        }
        ToysExpandableRow("更多数据", more, { more = it }) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                InfoLine("角色", "${overview.roleCardCount} 个")
                InfoLine("皮肤", "${overview.skinCount} 款")
                InfoLine("饰品", "${overview.adornCount} 件")
                if (overview.useHeroId > 0) InfoLine("常用角色", catalog.heroName(overview.useHeroId, language))
                InfoLine("信誉分", "${overview.creditScore} / 100")
                InfoLine("别人能看到", publicLabel(overview.showDataPublic, overview.showFightPublic))
                accountTime(overview.createdAtSec).takeIf { it.isNotEmpty() }?.let { InfoLine("注册时间", it) }
                accountTime(overview.lastLoginAtSec).takeIf { it.isNotEmpty() }?.let { InfoLine("上次登录", it) }
                Achievements(overview.achieveIds, catalog, language)
                if (overview.winMaps.isNotEmpty()) {
                    Text("赢过的地图", style = MaterialTheme.typography.titleSmall)
                    overview.winMaps.forEach { map ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            MapThumbBox(mapId = map.mapId, catalog = catalog, width = 52.dp, height = 36.dp)
                            Text(catalog.mapName(map.mapId, language), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${map.winCount} 胜", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** 生涯和战绩对别人公开了哪些。 */
internal fun publicLabel(career: Boolean, matches: Boolean): String = when {
    career && matches -> "生涯和战绩"
    career -> "只有生涯"
    matches -> "只有战绩"
    else -> "都不公开"
}

// ============================== 角色、好友 ==============================

@Composable
private fun RoleCard(role: AccountRoleEntry, catalog: AccountGameCatalog, language: String, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().toysPanel(ToysShape.Medium).padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HeroAvatarBox(heroId = role.heroId, catalog = catalog, size = 48.dp)
        Text(catalog.heroName(role.heroId, language), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${role.fightCount} 场", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        role.winRatePercent?.let {
            Text("胜率 ${it.roundToInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        }
    }
}

@Composable
private fun FriendRow(friend: AccountFriendEntry, catalog: AccountGameCatalog, onOpen: () -> Unit, modifier: Modifier) {
    ToysLazyRow(modifier.padding(horizontal = 4.dp), onActive = {}, onClick = onOpen) {
        PlayerAvatarBox(headIcon = friend.headIcon, fallback = friend.name, catalog = catalog, size = 44.dp)
        ToysRowText(friend.note.ifBlank { friend.name }, friendDetail(friend))
        PresencePill(friend.presence)
    }
}

/** 好友那一行的说明：有备注时补上昵称，离线时说多久前在线，在房间里说人数。 */
internal fun friendDetail(friend: AccountFriendEntry): String = listOfNotNull(
    friend.name.takeIf { friend.note.isNotBlank() },
    "Lv.${friend.level}",
    when {
        friend.presence == FriendPresence.OFFLINE -> accountTime(friend.offlineTimeSec, short = true).takeIf { it.isNotEmpty() }?.let { "$it 离线" }
        friend.roomId > 0L && friend.playerCount > 0 -> "房间里 ${friend.playerCount} 人"
        else -> null
    },
).joinToString("，")

// ============================== 战绩 ==============================

/** 一局战绩，点开看同局玩家（demo-09）；点玩家去查档案。 */
@Composable
private fun MatchRow(
    match: AccountMatchSummary,
    mapId: Int?,
    ownerUid: Long,
    expanded: Boolean,
    loading: Boolean,
    error: String?,
    players: List<AccountMatchPlayer>?,
    catalog: AccountGameCatalog,
    language: String,
    onToggle: () -> Unit,
    onLookupPlayer: (Long) -> Unit,
    modifier: Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.padding(horizontal = 4.dp)) {
        ToysLazyRow(
            Modifier.semantics { stateDescription = if (expanded) "已展开" else "已收起" },
            onActive = {},
            onClick = onToggle,
        ) {
            if (mapId != null) MapThumbBox(mapId = mapId, catalog = catalog, width = 60.dp, height = 44.dp)
            else HeroAvatarBox(heroId = match.heroId, catalog = catalog, size = 44.dp)
            ToysRowText(
                mapId?.let { catalog.mapName(it, language) } ?: AccountModeNames.mapTypeName(match.mapType),
                listOfNotNull(
                    match.heroId.takeIf { it > 0 }?.let { catalog.heroName(it, language) },
                    accountTime(match.timeSec, short = true).takeIf { it.isNotEmpty() },
                ).joinToString("，"),
            )
            if (match.rank > 0) Pill(
                "第 ${match.rank} 名",
                if (match.rank == 1) scheme.primaryContainer else scheme.secondaryContainer,
                if (match.rank == 1) scheme.onPrimaryContainer else scheme.onSecondaryContainer,
            )
            Icon(
                painterResource(R.drawable.ic_expand_more),
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotateOnExpand(expanded),
            )
        }
        MotionExpandable(expanded) {
            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    loading -> Text("正在读取同局玩家…", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    error != null -> MessageBanner(error)
                    players.isNullOrEmpty() -> Text("服务器没有给出这一局的明细。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    else -> players.forEach { PlayerRow(it, it.uid == ownerUid, catalog, language) { onLookupPlayer(it.uid) } }
                }
                val source = listOfNotNull(
                    AccountModeNames.mapTypeName(match.mapType),
                    match.version.takeIf { it.isNotBlank() }?.let { "版本 $it" },
                    match.replayId.takeIf { it.isNotBlank() }?.let { "回放 $it" },
                ).joinToString("，")
                Text(source, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun PlayerRow(player: AccountMatchPlayer, owner: Boolean, catalog: AccountGameCatalog, language: String, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ToysShape.Small)
            .background(if (owner) scheme.primaryContainer else scheme.rowHighlight)
            .clickable(role = Role.Button, onClickLabel = "看玩家档案", onClick = onOpen)
            .heightIn(min = 52.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (player.rank > 0) "${player.rank}" else "", Modifier.width(18.dp), style = MaterialTheme.typography.titleSmall)
        HeroAvatarBox(heroId = player.heroId, catalog = catalog, size = 36.dp)
        ToysRowText(
            player.name + if (player.gaveUp) "（中途退出）" else "",
            "${catalog.heroName(player.heroId, language)}，${player.inMatchLevel} 星，星币 ${player.gold}",
            subtitleMaxLines = 1,
        )
        PlayerAvatarBox(headIcon = player.headIcon, fallback = player.name, catalog = catalog, size = 28.dp)
    }
}

// ============================== 查玩家 ==============================

@Composable
private fun LookupField(controller: AccountController) {
    val focus = LocalFocusManager.current
    var shakes by remember { mutableIntStateOf(0) }
    val error = controller.lookupError
    LaunchedEffect(error) { if (error != null) shakes++ }
    fun submit() {
        controller.lookupPlayer()
        // 同一个错误再点一次也要抖。
        if (controller.lookupError != null && controller.lookupError == error) shakes++
        focus.clearFocus()
    }
    Column(Modifier.padding(bottom = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ToysSearchField(
                controller.lookupInput,
                { controller.lookupInput = it.filter(Char::isDigit) },
                "输入玩家的 UID",
                Modifier.weight(1f).shake(shakes),
                onSearch = ::submit,
                keyboardType = KeyboardType.Number,
            )
            ToysPillButton(if (controller.lookupLoading) "查询中…" else "查询", ::submit, enabled = !controller.lookupLoading && controller.lookupInput.isNotBlank())
        }
        ErrorCapsule(error)
    }
}

/** 查到的玩家：档案和四个数字；没公开的部分直接说没公开。 */
@Composable
private fun PlayerCard(player: PlayerLookupResult, catalog: AccountGameCatalog, language: String, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().toysPanel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PlayerAvatarBox(headIcon = player.headIcon, fallback = player.name, catalog = catalog, size = 52.dp)
                ToysRowText(
                    player.name,
                    listOfNotNull(
                        "Lv.${player.level}",
                        "UID ${player.uid}",
                        player.guild?.let { "公会「${it.name}」" },
                        if (player.roomId > 0L && player.playerCount > 0) "房间里 ${player.playerCount} 人" else null,
                    ).joinToString("，"),
                )
                PresencePill(player.presence)
            }
            if (player.showDataPublic || player.fightCount > 0) {
                Row {
                    Metric("对局", "${player.fightCount}", Modifier.weight(1f))
                    Metric("胜场", "${player.winCount}", Modifier.weight(1f))
                    Metric("胜率", percentText(player.winRatePercent), Modifier.weight(1f))
                    Metric("获赞", "${player.praiseNum}", Modifier.weight(1f))
                }
                Text(
                    "${player.roleCardCount} 个角色，${player.skinCount} 款皮肤，${player.adornCount} 件饰品",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            } else Text("对方没有公开生涯。", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Achievements(player.achieveIds, catalog, language)
        }
        Text(
            when {
                player.recentMatches.isNotEmpty() -> "近期战绩"
                player.showFightPublic -> "还没有近期战绩。"
                else -> "对方没有公开战绩。"
            },
            Modifier.padding(horizontal = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = scheme.onSurfaceVariant,
        )
    }
}
