package com.hiynet.aspatoys.ui.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.hiynet.aspatoys.ui.theme.ToysPageHeading
import com.hiynet.aspatoys.ui.theme.ToysSection
import com.hiynet.aspatoys.ui.theme.toysPanel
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

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val mapColumns = if (maxWidth >= 560.dp) 3 else 2
        val roleColumns = when {
            maxWidth >= 600.dp -> 4
            maxWidth >= 360.dp -> 4
            else -> 3
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
        item(key = "account-header") {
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
            item(key = "account-consent") {
                AccountConsentCard(onAccept = controller::acceptConsent)
            }
            return@LazyColumn
        }

        // 凭据 Mod 与环境状态卡片
        item(key = "account-mod-status") {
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
            item(key = "account-scan-error") {
                MessageBanner(text = controller.scanError!!)
            }
        }

        if (controller.statusError != null) {
            item(key = "account-status-error") {
                MessageBanner(text = controller.statusError!!)
            }
        }

        if (overview != null) {
            item(key = "account-overview") {
                AccountOverviewCard(
                    overview = overview,
                    catalog = controller.catalog,
                    language = lang,
                )
            }

            item(key = "account-stats") {
                AccountStatsCard(
                    overview = overview,
                    catalog = controller.catalog,
                    language = lang,
                    mapColumns = mapColumns,
                )
            }

            item(key = "account-tabs") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AccountController.Tab.entries.forEach { tab ->
                        val badge = when (tab) {
                            AccountController.Tab.ROLES -> " (${overview.roles.size})"
                            AccountController.Tab.FRIENDS -> if (controller.friends.isNotEmpty()) " (${controller.friends.size})" else ""
                            AccountController.Tab.MATCHES -> " (${overview.recentMatches.size})"
                            AccountController.Tab.LOOKUP -> ""
                        }
                        FilterChip(
                            selected = controller.activeTab == tab,
                            onClick = { controller.activeTab = tab },
                            label = { Text("${tab.label}$badge") },
                        )
                    }
                }
            }

            when (controller.activeTab) {
                AccountController.Tab.ROLES -> {
                    item(key = "roles-filter") {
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
                        item(key = "roles-empty") {
                            EmptyAccountHint("没有匹配的角色。")
                        }
                    } else {
                        val roleRows = filteredRoles.chunked(roleColumns)
                        items(roleRows, key = { row -> "role-row:" + row.joinToString(",") { it.heroId.toString() } }) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                row.forEach { role ->
                                    RoleCompactCard(
                                        role = role,
                                        catalog = controller.catalog,
                                        language = lang,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                repeat(roleColumns - row.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                AccountController.Tab.FRIENDS -> {
                    item(key = "friends-toolbar") {
                        FriendsToolbar(controller)
                    }
                    if (controller.friendsError != null) {
                        item(key = "friends-error") {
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
                        item(key = "friends-loading") {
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
                        item(key = "friends-empty") {
                            EmptyAccountHint(if (controller.friends.isEmpty()) "好友列表为空。" else "没有匹配的好友。")
                        }
                    } else {
                        items(filteredFriends, key = { "friend:${it.uid}" }) { friend ->
                            FriendRowCard(
                                friend = friend,
                                catalog = controller.catalog,
                                onLookup = { controller.lookupPlayer(friend.uid.toString()) },
                            )
                        }
                    }
                }

                AccountController.Tab.MATCHES -> {
                    if (overview.recentMatches.isEmpty()) {
                        item(key = "matches-empty") {
                            EmptyAccountHint("服务器未返回近期对局记录。")
                        }
                    } else {
                        items(overview.recentMatches, key = { "match:${it.stableKey}" }) { match ->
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
                                onToggle = { controller.toggleMatchDetail(overview.uid, match) },
                                onLookupPlayer = { uid -> controller.lookupPlayer(uid.toString()) },
                            )
                        }
                    }
                }

                AccountController.Tab.LOOKUP -> {
                    item(key = "lookup-panel") {
                        PlayerLookupInputCard(controller)
                    }
                    if (controller.lookupError != null) {
                        item(key = "lookup-error") {
                            MessageBanner(text = controller.lookupError!!)
                        }
                    }
                    val res = controller.lookupResult
                    if (res != null) {
                        item(key = "lookup-result") {
                            PlayerLookupResultCard(
                                result = res,
                                replayMapIds = controller.replayMapIds,
                                catalog = controller.catalog,
                                language = lang,
                                expandedKey = controller.expandedMatchKey,
                                loadingKey = controller.matchDetailLoadingKey,
                                detailError = controller.matchDetailError,
                                matchDetails = controller.matchDetails,
                                onToggleMatch = { m -> controller.toggleMatchDetail(res.uid, m) },
                                onLookupPlayer = { uid -> controller.lookupPlayer(uid.toString()) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "account-privacy-footer") {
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
                Text(
                    when {
                        !controller.credentialModInstalled -> "尚未安装：需从市场下载安装后进入游戏导出凭据"
                        !controller.credentialModEnabled -> "已安装 v${controller.credentialModVersion}（当前停用）"
                        else -> "已启用" + if (controller.credentialModVersion.isNotBlank()) " v${controller.credentialModVersion}" else ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                !controller.credentialModInstalled -> FilledTonalButton(onClick = onDownloadMod) {
                    Text("去市场下载")
                }
                !controller.credentialModEnabled -> FilledTonalButton(onClick = controller::enableCredentialMod) {
                    Text("立即启用")
                }
                else -> Pill(
                    "已就绪",
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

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
                OutlinedButton(onClick = controller::refreshEnvironment, enabled = !controller.scanning) {
                    Text(if (controller.scanning) "扫描中…" else "刷新凭据")
                }
                if (!controller.credentialModInstalled) {
                    Button(onClick = onDownloadMod) { Text("下载凭据 Mod") }
                }
                TextButton(onClick = onOpenLoader) { Text("查看加载器状态") }
            }
        } else {
            Text(
                "选择本地账号凭据（共 ${controller.credentials.size} 个）",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                controller.credentials.forEach { item ->
                    FilterChip(
                        selected = item.uid == controller.selectedUid,
                        onClick = { controller.selectUid(item.uid) },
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

            if (selectedSummary != null) {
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
                    OutlinedButton(onClick = controller::connect, enabled = !controller.connecting) {
                        Text("重新同步")
                    }
                } else {
                    Button(
                        onClick = controller::connect,
                        enabled = !controller.connecting && selectedSummary != null,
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
                OutlinedButton(onClick = controller::refreshEnvironment, enabled = !controller.scanning) {
                    Text("刷新凭据")
                }
                TextButton(onClick = onRequestDelete, enabled = selectedSummary != null && !controller.connecting) {
                    Text("删除凭据", color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onShowGuide) {
                    Text(if (guideVisible) "收起说明" else "获取教程")
                }
            }
        }

        if (guideVisible) {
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
                    Text(
                        "UID ${overview.uid} · Lv.${overview.level}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = scheme.onSurfaceVariant,
                    )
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
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("等级经验", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                        Text(
                            "${overview.exp} / ${overview.expNeed}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { fraction },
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
            Text(
                "地图胜场（${overview.winMaps.size}）",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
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
                            Text(
                                value,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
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
) {
    Row(
        modifier = Modifier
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
    onToggle: () -> Unit,
    onLookupPlayer: (Long) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .toysPanel(14)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(12.dp),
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
            Text(
                if (expanded) "收起" else "明细",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.primary,
            )
        }

        if (expanded) {
            HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.45f))
            when {
                loadingDetail -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("正在拉取同局玩家明细…", style = MaterialTheme.typography.bodySmall)
                }

                detailError != null -> MessageBanner(text = detailError)

                players.isNullOrEmpty() -> Text(
                    "暂无单局明细数据。",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )

                else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    players.forEach { p ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (p.uid == selfUid) scheme.primaryContainer.copy(alpha = 0.25f)
                                    else scheme.surfaceContainerHigh.copy(alpha = 0.5f),
                                )
                                .heightIn(min = 48.dp)
                                .clickable(role = Role.Button) { onLookupPlayer(p.uid) }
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

@Composable
private fun PlayerLookupInputCard(controller: AccountController) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val submit: () -> Unit = {
        controller.lookupPlayer()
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
                placeholder = { Text("输入玩家数字 UID") },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f),
            )
            Button(onClick = submit, enabled = !controller.lookupLoading) {
                Text(if (controller.lookupLoading) "查询中…" else "查询")
            }
        }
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
    onToggleMatch: (AccountMatchSummary) -> Unit,
    onLookupPlayer: (Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
