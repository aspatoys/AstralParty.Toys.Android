package com.hiynet.aspatoys.ui.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.account.AccountCredentialSummary
import com.hiynet.aspatoys.data.account.AccountCredentials
import com.hiynet.aspatoys.data.account.AccountFriendEntry
import com.hiynet.aspatoys.data.account.AccountGameCatalog
import com.hiynet.aspatoys.data.account.AccountMatchPlayer
import com.hiynet.aspatoys.data.account.AccountMatchSummary
import com.hiynet.aspatoys.data.account.AccountModeNames
import com.hiynet.aspatoys.data.account.AccountOverview
import com.hiynet.aspatoys.data.account.AccountRoleEntry
import com.hiynet.aspatoys.data.account.FriendPresence
import com.hiynet.aspatoys.data.account.PlayerLookupResult
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.RollingNumber
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.motion.SlidingPillSegmentedRow
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysMotion
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.ToysSection
import com.hiynet.aspatoys.ui.theme.toysPanel
import com.hiynet.aspatoys.ui.theme.toysPressFeedback
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DateTimeFmt: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.getDefault()).withZone(ZoneId.systemDefault())

@Composable
fun AccountScreen(
    controller: AccountController,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(controller.consentGranted) {
        controller.onEnter()
    }

    var confirmDelete by remember { mutableStateOf(false) }
    var showGuide by remember { mutableStateOf(false) }

    val overview = controller.overview
    val lang = controller.language
    val reducedMotion = rememberReducedMotion()

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val mapColumns = if (maxWidth >= 560.dp) 3 else 2
        val roleColumns = if (maxWidth >= 360.dp) 4 else 3

        LazyVerticalGrid(
            columns = GridCells.Fixed(roleColumns),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "account-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = "返回",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    ToysPageHeading(
                        title = "我的账号",
                        subtitle = "读取本机游戏导出的账号凭据，直连游戏服务器查看生涯、角色、好友与战绩。",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (!controller.consentGranted) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "account-consent") {
                    AccountConsentCard(onAccept = controller::acceptConsent)
                }
                return@LazyVerticalGrid
            }

            // 凭据 Mod 与环境状态卡片
            item(span = { GridItemSpan(maxLineSpan) }, key = "account-mod-status") {
                CredentialControlCard(
                    controller = controller,
                    onDownloadMod = { onOpenMarketMod(AccountCredentials.CredentialModId) },
                    onOpenLoader = onOpenLoader,
                    onRequestDelete = { confirmDelete = true },
                    onShowGuide = { showGuide = !showGuide },
                    guideVisible = showGuide,
                )
            }

            if (controller.scanError != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "account-scan-error") {
                    MessageBanner(text = controller.scanError!!)
                }
            }

            if (controller.statusError != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "account-status-error") {
                    MessageBanner(text = controller.statusError!!)
                }
            }

            if (overview != null) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "account-overview") {
                    AccountOverviewCard(
                        overview = overview,
                        catalog = controller.catalog,
                        language = lang,
                        reducedMotion = reducedMotion,
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "account-stats") {
                    AccountStatsCard(
                        overview = overview,
                        catalog = controller.catalog,
                        language = lang,
                        mapColumns = mapColumns,
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }, key = "account-tabs") {
                    SlidingPillSegmentedRow(
                        options = AccountController.Tab.entries,
                        selected = controller.activeTab,
                        onSelect = { controller.activeTab = it },
                        equalWidth = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) { tab, sel ->
                        val count = when (tab) {
                            AccountController.Tab.ROLES -> overview.roles.size
                            AccountController.Tab.FRIENDS -> if (controller.friends.isNotEmpty()) controller.friends.size else null
                            AccountController.Tab.MATCHES -> overview.recentMatches.size
                            AccountController.Tab.LOOKUP -> null
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                tab.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1,
                            )
                            if (count != null) {
                                Text(
                                    " (",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                RollingNumber(
                                    "$count",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    ),
                                )
                                Text(
                                    ")",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            }
                        }
                    }
                }

                when (controller.activeTab) {
                    AccountController.Tab.ROLES -> {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "roles-filter") {
                            RolesFilterBar(controller)
                        }
                        val filteredRoles = overview.roles.filter { role ->
                            if (controller.onlyPlayedRoles && role.fightCount <= 0) return@filter false
                            val q = controller.roleQuery.trim()
                            if (q.isEmpty()) return@filter true
                            val name = controller.catalog.heroName(role.heroId, lang)
                            name.contains(q, ignoreCase = true) || role.heroId.toString().contains(q)
                        }
                        if (filteredRoles.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "roles-empty") {
                                EmptyAccountHint("没有匹配的角色。")
                            }
                        } else {
                            // 单卡稳定身份让筛选后跨行的角色也能回到正确的位置。
                            items(filteredRoles, key = { "role:${it.heroId}" }) { role ->
                                RoleCompactCard(
                                    role = role,
                                    catalog = controller.catalog,
                                    language = lang,
                                    modifier = if (reducedMotion) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().animateItem(),
                                )
                            }
                        }
                    }

                    AccountController.Tab.FRIENDS -> {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "friends-toolbar") {
                            FriendsToolbar(controller)
                        }
                        if (controller.friendsError != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "friends-error") {
                                MessageBanner(text = controller.friendsError!!)
                            }
                        }
                        val filteredFriends = controller.friends.filter { f ->
                            if (controller.onlyOnlineFriends && f.presence == FriendPresence.OFFLINE) return@filter false
                            val q = controller.friendQuery.trim()
                            if (q.isEmpty()) return@filter true
                            f.name.contains(q, ignoreCase = true) ||
                                f.note.contains(q, ignoreCase = true) ||
                                f.uid.toString().contains(q)
                        }
                        if (controller.friendsLoading && controller.friends.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "friends-loading") {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("正在拉取好友列表…", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        } else if (filteredFriends.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "friends-empty") {
                                EmptyAccountHint(if (controller.friends.isEmpty()) "好友列表为空。" else "没有匹配的好友。")
                            }
                        } else {
                            items(filteredFriends, span = { GridItemSpan(maxLineSpan) }, key = { "friend:${it.uid}" }) { friend ->
                                FriendRowCard(
                                    friend = friend,
                                    catalog = controller.catalog,
                                    onLookup = { controller.lookupPlayer(friend.uid.toString()) },
                                    modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                                )
                            }
                        }
                    }

                    AccountController.Tab.MATCHES -> {
                        if (overview.recentMatches.isEmpty()) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "matches-empty") {
                                EmptyAccountHint("服务器未返回近期对局记录。")
                            }
                        } else {
                            items(overview.recentMatches, span = { GridItemSpan(maxLineSpan) }, key = { "match:${it.stableKey}" }) { match ->
                                val expanded = controller.expandedMatchKey == match.stableKey
                                MatchRowCard(
                                    match = match,
                                    mapId = match.mapId ?: controller.replayMapIds[match.replayId],
                                    selfUid = overview.uid,
                                    expanded = expanded,
                                    loadingDetail = controller.matchDetailLoadingKey == match.stableKey,
                                    detailError = if (expanded) controller.matchDetailError else null,
                                    players = controller.matchDetails[match.stableKey],
                                    catalog = controller.catalog,
                                    language = lang,
                                    reducedMotion = reducedMotion,
                                    onToggle = { controller.toggleMatchDetail(overview.uid, match) },
                                    onLookupPlayer = { uid -> controller.lookupPlayer(uid.toString()) },
                                    modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                                )
                            }
                        }
                    }

                    AccountController.Tab.LOOKUP -> {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "lookup-panel") {
                            PlayerLookupInputCard(controller)
                        }
                        val res = controller.lookupResult
                        if (res != null) {
                            item(span = { GridItemSpan(maxLineSpan) }, key = "lookup-result") {
                                PlayerLookupResultCard(
                                    result = res,
                                    replayMapIds = controller.replayMapIds,
                                    catalog = controller.catalog,
                                    language = lang,
                                    expandedKey = controller.expandedMatchKey,
                                    loadingKey = controller.matchDetailLoadingKey,
                                    detailError = controller.matchDetailError,
                                    matchDetails = controller.matchDetails,
                                    reducedMotion = reducedMotion,
                                    onToggleMatch = { m -> controller.toggleMatchDetail(res.uid, m) },
                                    onLookupPlayer = { uid -> controller.lookupPlayer(uid.toString()) },
                                    modifier = if (reducedMotion) Modifier else Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }, key = "account-privacy-footer") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = controller::revokeConsent) {
                        Text("撤回免责声明")
                    }
                }
            }
        }
    }

    if (confirmDelete && controller.selectedUid != null) {
        ConfirmDialog(
            title = "删除本地账号凭据？",
            lines = listOf(
                "将删除加载器目录中 UID ${controller.selectedUid} 的 account.json 凭据文件。",
                "这不会影响你的游戏账号；之后再次进入游戏主界面可重新导出。",
            ),
            confirmLabel = "确认删除",
            danger = true,
            onConfirm = {
                confirmDelete = false
                controller.deleteSelectedCredential()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun AccountConsentCard(onAccept: () -> Unit) {
    ToysSection("使用前请阅读并确认") {
        Text(
            "「我的账号」通过读取游戏内 `AccountCredentialMod` 导出的本地凭据，直接向官方游戏服务器发起只读查询（昵称、等级、生涯、角色、好友与战绩）。",
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            "· 所有凭据仅在你的设备本地读取与直连官方服务器，不会上传到任何第三方服务，也绝不写入日志或诊断包。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "· 注意：官方服务器同一时间只允许一个客户端在线。点击「连接」会顶掉同一账号正在运行的游戏客户端，请先退出游戏再连接。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        Text(
            "· 国际服凭据为短期 JWT（约 1 小时有效），过期后重新进一次游戏主界面即可自动刷新。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onAccept, modifier = Modifier.fillMaxWidth()) {
            Text("我已知晓并启用「我的账号」")
        }
    }
}

@Composable
private fun CredentialControlCard(
    controller: AccountController,
    onDownloadMod: () -> Unit,
    onOpenLoader: () -> Unit,
    onRequestDelete: () -> Unit,
    onShowGuide: () -> Unit,
    guideVisible: Boolean,
) {
    val selectedSummary: AccountCredentialSummary? =
        controller.credentials.firstOrNull { it.uid == controller.selectedUid }

    ToysSection("凭据与连接") {
        var details by remember(controller.connected, controller.selectedUid) { mutableStateOf(false) }
        val compact = controller.connected && selectedSummary != null
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("已连接 · UID ${selectedSummary.uid}", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                TextButton(onClick = { details = !details }) {
                    RollingReel(details, label = "account-switch") { open ->
                        Text(if (open) "收起" else "切换账号")
                    }
                }
            }
        }
        MotionExpandable(!compact || details) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val modStateKey = when {
                    !controller.credentialModInstalled -> 0
                    !controller.credentialModEnabled -> 1
                    else -> 2
                }
                // Mod 安装状态行
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "获取账号凭据 Mod（AccountCredentialMod）",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        RollingReel(
                            targetState = modStateKey to controller.credentialModVersion,
                            direction = { from, to -> if (to.first >= from.first) 1 else -1 },
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.TopStart,
                            label = "account-mod-status-text",
                        ) { (state, ver) ->
                            Text(
                                when (state) {
                                    0 -> "尚未安装：需从市场下载安装后进入游戏导出凭据"
                                    1 -> "已安装 v$ver（当前停用）"
                                    else -> "已启用" + if (ver.isNotBlank()) " v$ver" else ""
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val reducedMotion = rememberReducedMotion()
                    AnimatedContent(
                        targetState = modStateKey,
                        transitionSpec = {
                            if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                            else fadeIn(tween(ToysMotion.Enter)) togetherWith fadeOut(tween(ToysMotion.Fast))
                        },
                        label = "account-mod-action",
                    ) { stateKey ->
                        when (stateKey) {
                            0 -> FilledTonalButton(onClick = onDownloadMod) {
                                Text("去市场下载")
                            }
                            1 -> FilledTonalButton(onClick = controller::enableCredentialMod) {
                                Text("立即启用")
                            }
                            else -> Pill(
                                "已就绪",
                                MaterialTheme.colorScheme.primaryContainer,
                                MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            }
        }

        if (controller.credentials.isEmpty()) {
            Text(
                "尚未检测到已导出的账号凭据。请先确保已安装加载器与「获取账号凭据」Mod，启动游戏进入主界面后再返回点击「刷新凭据」。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = controller::refreshEnvironment, enabled = !controller.scanning && !controller.connecting) {
                    RollingReel(
                        targetState = controller.scanning,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "account-refresh-empty-label",
                    ) { scanning ->
                        Text(if (scanning) "扫描中…" else "刷新凭据", maxLines = 1)
                    }
                }
                if (!controller.credentialModInstalled) {
                    Button(onClick = onDownloadMod) { Text("下载凭据 Mod") }
                }
                TextButton(onClick = onOpenLoader) { Text("查看加载器状态") }
            }
        } else {
            MotionExpandable(!compact || details) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "选择本地账号凭据（共 ",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        RollingNumber(
                            text = "${controller.credentials.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            " 个）",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        controller.credentials.forEach { item ->
                            FilterChip(
                                selected = item.uid == controller.selectedUid,
                                onClick = { controller.selectUid(item.uid) },
                                enabled = !controller.scanning && !controller.connecting,
                                label = {
                                    Text(
                                        buildString {
                                            append("UID ${item.uid} · ${AccountModeNames.regionLabel(item.region)}")
                                            if (item.jwtExpired) append("（已过期）")
                                        },
                                    )
                                },
                            )
                        }
                    }

                }
            }

            if (selectedSummary != null && (!compact || details)) {
                Text(
                    buildString {
                        append("服务器：${selectedSummary.host}:${selectedSummary.port}")
                        if (selectedSummary.clientVersion.isNotBlank()) {
                            append(" · 客户端 ${selectedSummary.clientVersion}")
                        }
                        if (selectedSummary.protocolVersion.isNotBlank()) {
                            append("（资源 ${selectedSummary.protocolVersion}）")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (selectedSummary.jwtExpired) {
                    MessageBanner(
                        text = "该国际服凭据的 JWT 已过期，请重新进入游戏主界面刷新凭据后再连接。",
                        container = MaterialTheme.colorScheme.errorContainer,
                        content = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (controller.connected) {
                    Button(onClick = controller::disconnect) { Text("断开连接") }
                    OutlinedButton(onClick = controller::connect, enabled = !controller.connecting && !controller.scanning) {
                        Text("重新同步")
                    }
                } else {
                    Button(
                        onClick = controller::connect,
                        enabled = !controller.connecting && !controller.scanning && selectedSummary != null,
                    ) {
                        if (controller.connecting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("连接中…")
                        } else {
                            Text("连接游戏服务器")
                        }
                    }
                }
                OutlinedButton(onClick = controller::refreshEnvironment, enabled = !controller.scanning && !controller.connecting) {
                    RollingReel(
                        targetState = controller.scanning,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "account-refresh-label",
                    ) { scanning ->
                        Text(if (scanning) "扫描中…" else "刷新凭据", maxLines = 1)
                    }
                }
                TextButton(onClick = onRequestDelete, enabled = selectedSummary != null && !controller.connecting && !controller.scanning) {
                    Text("删除凭据", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onShowGuide) {
                    RollingReel(
                        targetState = guideVisible,
                        direction = { _, to -> if (to) 1 else -1 },
                        contentAlignment = Alignment.Center,
                        label = "account-guide-toggle",
                    ) { visible ->
                        Text(if (visible) "收起说明" else "获取教程", maxLines = 1)
                    }
                }
            }
        }

        MotionExpandable(expanded = guideVisible) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("凭据获取步骤", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text("1. 在「加载器」页安装并启用 CesiumLoader，再从市场安装「获取账号凭据（AccountCredentialMod）」。", style = MaterialTheme.typography.bodySmall)
                    Text("2. 启动游戏并登录进入游戏大厅（主界面），Mod 会自动把凭据写入加载器目录下的 usercredentials/<UID>/account.json。", style = MaterialTheme.typography.bodySmall)
                    Text("3. 退出游戏后回到本页点「刷新凭据」再点「连接游戏服务器」即可。", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AccountOverviewCard(
    overview: AccountOverview,
    catalog: AccountGameCatalog,
    language: String,
    reducedMotion: Boolean,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                HeroAvatarBox(heroId = overview.useHeroId, catalog = catalog, size = 56.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            overview.nick,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Pill(
                            AccountModeNames.regionLabel(overview.region),
                            scheme.primaryContainer,
                            scheme.onPrimaryContainer,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "UID ${overview.uid} · Lv.",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant,
                        )
                        RollingNumber(
                            "${overview.level}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Pill(if (overview.showDataPublic) "生涯公开" else "生涯私密")
                        Pill(if (overview.showFightPublic) "战绩公开" else "战绩私密")
                        if (overview.useHeroId > 0) {
                            Pill("常用：${catalog.heroName(overview.useHeroId, language)}")
                        }
                    }
                }
            }

            if (overview.expNeed > 0) {
                val fraction = (overview.exp.toFloat() / overview.expNeed.toFloat()).coerceIn(0f, 1f)
                val animatedFraction by animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = if (reducedMotion) snap() else MotionSprings.Smooth.spec(),
                    label = "account-exp",
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("等级经验", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        val expStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RollingNumber("${overview.exp}", style = expStyle, color = scheme.onSurfaceVariant)
                            Text(" / ", style = expStyle, color = scheme.onSurfaceVariant)
                            RollingNumber("${overview.expNeed}", style = expStyle, color = scheme.onSurfaceVariant)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { animatedFraction },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountStatsCard(
    overview: AccountOverview,
    catalog: AccountGameCatalog,
    language: String,
    mapColumns: Int,
) {
    ToysSection("生涯统计") {
        val metrics = listOf(
            "总对局" to overview.fightCount.toString(),
            "胜场" to overview.winCount.toString(),
            "胜率" to String.format(Locale.US, "%.1f%%", overview.winRatePercent),
            "获赞数" to overview.praiseNum.toString(),
            "拥有角色" to overview.roleCardCount.toString(),
            "皮肤数" to overview.skinCount.toString(),
            "饰品数" to overview.adornCount.toString(),
            "通关地图" to overview.winMaps.size.toString(),
            "信誉分" to "${overview.creditScore} / 100",
        )
        MetricGrid(metrics)

        // 时间与较长字段单独占全宽展示，避免在 3 列网格里被截断。
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (overview.useHeroId > 0) {
                    AccountDetailRow("最常用角色", catalog.heroName(overview.useHeroId, language))
                }
                AccountDetailRow("注册时间", formatEpochSec(overview.createdAtSec), monospace = true)
                AccountDetailRow("上次登录", formatEpochSec(overview.lastLoginAtSec), monospace = true)
            }
        }

        if (overview.achieveIds.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("展示成就", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                overview.achieveIds.forEach { id ->
                    Pill(
                        catalog.achieveName(id, language),
                        MaterialTheme.colorScheme.tertiaryContainer,
                        MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }

        if (overview.winMaps.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            val mapHeadingStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("地图胜场（", style = mapHeadingStyle)
                RollingNumber("${overview.winMaps.size}", style = mapHeadingStyle)
                Text("）", style = mapHeadingStyle)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                overview.winMaps.chunked(mapColumns).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEach { wm ->
                            Surface(
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            ) {
                                Row(
                                    modifier = Modifier.padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    MapThumbBox(mapId = wm.mapId, catalog = catalog, width = 52.dp, height = 36.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            catalog.mapName(wm.mapId, language),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "${wm.winCount} 胜",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                        }
                        repeat(mapColumns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountDetailRow(label: String, value: String, monospace: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
        )
    }
}

private val SINGLE_METRIC_NUMBER_REGEX = Regex("^\\d+(?:\\.\\d+)?%?$")

@Composable
private fun MetricGrid(items: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                row.forEach { (label, value) ->
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val valueStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                            if (SINGLE_METRIC_NUMBER_REGEX.matches(value)) {
                                RollingNumber(value, style = valueStyle)
                            } else {
                                Text(
                                    value,
                                    style = valueStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun RolesFilterBar(controller: AccountController) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = controller.roleQuery,
            onValueChange = { controller.roleQuery = it },
            singleLine = true,
            placeholder = { Text("搜索角色名称或 ID") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                keyboardController?.hide()
            }),
            modifier = Modifier.fillMaxWidth(),
        )
        FilterChip(
            selected = controller.onlyPlayedRoles,
            onClick = { controller.onlyPlayedRoles = !controller.onlyPlayedRoles },
            label = { Text("仅看有参战记录") },
        )
    }
}

@Composable
private fun RoleCompactCard(
    role: AccountRoleEntry,
    catalog: AccountGameCatalog,
    language: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .toysPanel(12)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HeroAvatarBox(heroId = role.heroId, catalog = catalog, size = 48.dp)
        Text(
            text = catalog.heroName(role.heroId, language),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = "${role.fightCount} 场",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = if (role.fightCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun FriendsToolbar(controller: AccountController) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = controller.friendQuery,
            onValueChange = { controller.friendQuery = it },
            singleLine = true,
            placeholder = { Text("搜索好友昵称、备注或 UID") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                focusManager.clearFocus()
                keyboardController?.hide()
            }),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = controller.onlyOnlineFriends,
                onClick = { controller.onlyOnlineFriends = !controller.onlyOnlineFriends },
                label = { Text("仅看在线") },
            )
            OutlinedButton(
                onClick = { controller.loadFriends(force = false) },
                enabled = !controller.friendsLoading,
            ) {
                Text(if (controller.friendsLoading) "刷新中…" else "刷新好友")
            }
        }
    }
}

@Composable
private fun FriendRowCard(
    friend: AccountFriendEntry,
    catalog: AccountGameCatalog,
    onLookup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toysPanel(14)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PlayerAvatarBox(headIcon = friend.headIcon, fallback = friend.name, catalog = catalog, size = 46.dp)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    friend.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                PresencePill(friend.presence)
            }
            Text(
                buildString {
                    append("UID ${friend.uid} · Lv.${friend.level}")
                    if (friend.note.isNotBlank()) append(" · 备注：${friend.note}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (friend.presence == FriendPresence.OFFLINE && friend.offlineTimeSec > 0L) {
                Text(
                    "上次离线：${formatEpochSec(friend.offlineTimeSec)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (friend.roomId > 0L) {
                Text(
                    "房间 ${friend.roomId}" + if (friend.playerCount > 0) "（${friend.playerCount} 人）" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        TextButton(onClick = onLookup) { Text("查玩家") }
    }
}

@Composable
private fun MatchRowCard(
    match: AccountMatchSummary,
    mapId: Int?,
    selfUid: Long,
    expanded: Boolean,
    loadingDetail: Boolean,
    detailError: String?,
    players: List<AccountMatchPlayer>?,
    catalog: AccountGameCatalog,
    language: String,
    reducedMotion: Boolean,
    onToggle: () -> Unit,
    onLookupPlayer: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val borderColor by animateColorAsState(
        targetValue = if (expanded) scheme.primary.copy(alpha = 0.55f) else scheme.outlineVariant.copy(alpha = 0.45f),
        animationSpec = if (reducedMotion) snap() else tween(ToysMotion.Enter),
        label = "match-border",
    )
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .toysPressFeedback(interactions)
            .clickable(
                interactionSource = interactions,
                indication = androidx.compose.foundation.LocalIndication.current,
                role = Role.Button,
                onClick = onToggle,
            ),
        shape = RoundedCornerShape(14.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (mapId != null) {
                MapThumbBox(mapId = mapId, catalog = catalog, width = 64.dp, height = 46.dp)
            } else {
                HeroAvatarBox(heroId = match.heroId, catalog = catalog, size = 46.dp)
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        mapId?.let { catalog.mapName(it, language) } ?: AccountModeNames.mapTypeName(match.mapType),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (match.rank > 0) {
                        Pill(
                            "第 ${match.rank} 名",
                            if (match.rank == 1) scheme.primaryContainer else scheme.secondaryContainer,
                            if (match.rank == 1) scheme.onPrimaryContainer else scheme.onSecondaryContainer,
                        )
                    }
                }
                Text(
                    buildString {
                        append(AccountModeNames.mapTypeName(match.mapType))
                        if (match.heroId > 0) append(" · ").append(catalog.heroName(match.heroId, language))
                        if (match.version.isNotBlank()) append(" · ").append(match.version)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    formatEpochSec(match.timeSec) + if (match.replayId.isNotBlank()) " · 回放 ${match.replayId}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                RollingReel(
                    targetState = expanded,
                    direction = { _, to -> if (to) 1 else -1 },
                    contentAlignment = Alignment.Center,
                    label = "match-expand-label",
                ) { isExpanded ->
                    Text(
                        if (isExpanded) "收起" else "明细",
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.primary,
                        maxLines = 1,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(16.dp).rotate(90f).rotateOnExpand(expanded),
                )
            }
        }

        MotionExpandable(expanded = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
                val detailState = when {
                    loadingDetail -> 0
                    detailError != null -> 1
                    players.isNullOrEmpty() -> 2
                    else -> 3
                }
                AnimatedContent(
                    targetState = detailState,
                    transitionSpec = {
                        if (reducedMotion) EnterTransition.None togetherWith ExitTransition.None
                        else fadeIn(tween(ToysMotion.Enter)) togetherWith fadeOut(tween(ToysMotion.Fast))
                    },
                    label = "match-detail-content",
                ) { state ->
                    when (state) {
                        0 -> Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在拉取同局玩家明细…", style = MaterialTheme.typography.bodySmall)
                        }

                        1 -> MessageBanner(text = detailError.orEmpty())

                        2 -> Text(
                            "暂无单局明细数据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                        )

                        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            players.orEmpty().forEach { p ->
                                val rowInteractions = remember(p.uid) { MutableInteractionSource() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (p.uid == selfUid) scheme.primaryContainer.copy(alpha = 0.25f)
                                            else scheme.surfaceContainerHigh.copy(alpha = 0.5f),
                                        )
                                        .heightIn(min = 48.dp)
                                        .toysPressFeedback(rowInteractions)
                                        .clickable(
                                            interactionSource = rowInteractions,
                                            indication = androidx.compose.foundation.LocalIndication.current,
                                            role = Role.Button,
                                        ) { onLookupPlayer(p.uid) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        if (p.rank > 0) "#${p.rank}" else "—",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = if (p.rank == 1) scheme.primary else scheme.onSurfaceVariant,
                                        modifier = Modifier.width(26.dp),
                                    )
                                    PlayerAvatarBox(headIcon = p.headIcon, fallback = p.name, catalog = catalog, size = 32.dp)
                                    HeroAvatarBox(heroId = p.heroId, catalog = catalog, size = 32.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                p.name,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false),
                                            )
                                            if (p.uid == selfUid) Pill("自己", scheme.primaryContainer, scheme.onPrimaryContainer)
                                            if (p.gaveUp) Pill("放弃", scheme.errorContainer, scheme.onErrorContainer)
                                        }
                                        Text(
                                            "${catalog.heroName(p.heroId, language)} · 账号 Lv.${p.playerLevel} · 升星 ${p.inMatchLevel} · 星币 ${p.gold}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = scheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun PlayerLookupInputCard(controller: AccountController) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var lookupShake by remember { mutableIntStateOf(0) }
    LaunchedEffect(controller.lookupError) {
        if (controller.lookupError != null) lookupShake++
    }
    val submit: () -> Unit = {
        val prevError = controller.lookupError
        controller.lookupPlayer()
        if (controller.lookupError != null && controller.lookupError == prevError) {
            lookupShake++
        }
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    ToysSection("按 UID 查询玩家") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = controller.lookupInput,
                onValueChange = { controller.lookupInput = it.filter { ch -> ch.isDigit() } },
                singleLine = true,
                isError = controller.lookupError != null,
                placeholder = { Text("输入玩家数字 UID") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f).shake(lookupShake),
            )
            Button(onClick = submit, enabled = !controller.lookupLoading) {
                RollingReel(
                targetState = controller.lookupLoading,
                modifier = Modifier.width(62.dp),
                contentAlignment = Alignment.Center,
                label = "account-lookup",
            ) { loading -> Text(if (loading) "查询中…" else "查询", maxLines = 1) }
            }
        }
        ErrorCapsule(controller.lookupError)
    }
}

@Composable
private fun PlayerLookupResultCard(
    result: PlayerLookupResult,
    replayMapIds: Map<String, Int>,
    catalog: AccountGameCatalog,
    language: String,
    expandedKey: String?,
    loadingKey: String?,
    detailError: String?,
    matchDetails: Map<String, List<AccountMatchPlayer>>,
    reducedMotion: Boolean,
    onToggleMatch: (AccountMatchSummary) -> Unit,
    onLookupPlayer: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ToysSection("玩家档案") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PlayerAvatarBox(headIcon = result.headIcon, fallback = result.name, catalog = catalog, size = 54.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(result.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        PresencePill(result.presence)
                    }
                    Text(
                        "UID ${result.uid} · Lv.${result.level}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    result.guild?.let { g ->
                        Text(
                            "公会：${g.name}（${g.memberCount} 人 · 上周活跃 ${g.lastWeekActiveCount}）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (result.roomId > 0L) {
                        Text(
                            "房间号 ${result.roomId}" + if (result.playerCount > 0) " · ${result.playerCount} 人" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Pill(if (result.showDataPublic) "生涯公开" else "生涯隐藏")
                Pill(if (result.showFightPublic) "战绩公开" else "战绩隐藏")
            }

            if (result.showDataPublic || result.fightCount > 0) {
                MetricGrid(
                    listOf(
                        "总对局" to result.fightCount.toString(),
                        "胜场" to result.winCount.toString(),
                        "胜率" to String.format(Locale.US, "%.1f%%", result.winRatePercent),
                        "获赞" to result.praiseNum.toString(),
                        "拥有角色" to result.roleCardCount.toString(),
                        "皮肤 / 饰品" to "${result.skinCount} / ${result.adornCount}",
                    ),
                )
            }

            if (result.achieveIds.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    result.achieveIds.forEach { id ->
                        Pill(
                            catalog.achieveName(id, language),
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }

        if (result.recentMatches.isNotEmpty()) {
            Text("TA 的近期战绩", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            result.recentMatches.forEach { match ->
                val expanded = expandedKey == match.stableKey
                MatchRowCard(
                    match = match,
                    mapId = match.mapId ?: replayMapIds[match.replayId],
                    selfUid = result.uid,
                    expanded = expanded,
                    loadingDetail = loadingKey == match.stableKey,
                    detailError = if (expanded) detailError else null,
                    players = matchDetails[match.stableKey],
                    catalog = catalog,
                    language = language,
                    reducedMotion = reducedMotion,
                    onToggle = { onToggleMatch(match) },
                    onLookupPlayer = onLookupPlayer,
                )
            }
        }
    }
}

@Composable
private fun PresencePill(presence: FriendPresence) {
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
private fun HeroAvatarBox(heroId: Int, catalog: AccountGameCatalog, size: Dp) {
    val image by produceState<ImageBitmap?>(null, heroId) {
        value = withContext(Dispatchers.IO) { catalog.loadHeroAvatar(heroId) }
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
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
private fun PlayerAvatarBox(headIcon: Int, fallback: String, catalog: AccountGameCatalog, size: Dp) {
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
private fun MapThumbBox(mapId: Int, catalog: AccountGameCatalog, width: Dp, height: Dp) {
    val image by produceState<ImageBitmap?>(null, mapId) {
        value = withContext(Dispatchers.IO) { catalog.loadMapThumb(mapId) }
    }
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(8.dp))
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
private fun EmptyAccountHint(text: String) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatEpochSec(epochSec: Long): String {
    if (epochSec <= 0L) return "—"
    return runCatching { DateTimeFmt.format(Instant.ofEpochSecond(epochSec)) }.getOrDefault("—")
}
