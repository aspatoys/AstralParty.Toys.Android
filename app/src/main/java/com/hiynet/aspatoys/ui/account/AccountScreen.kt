package com.hiynet.aspatoys.ui.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.data.account.AccountCredentials
import com.hiynet.aspatoys.data.account.AccountModeNames
import com.hiynet.aspatoys.ui.components.BlockedGroup
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.ToysChoiceRow
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPage
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.toysShuttle

/** 「我的账号」当前在哪一步：先看说明，再连接，连上之后看数据。 */
private enum class AccountStage { CONSENT, CONNECT, DATA }

@Composable
fun AccountScreen(
    controller: AccountController,
    onOpenMarketMod: (String) -> Unit,
    onOpenLoader: () -> Unit,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    bottomInset: Dp = 0.dp,
) {
    LaunchedEffect(controller.consentGranted) { controller.onEnter() }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    // 「同步」会先断开再连上，那段时间留在数据页，不闪回连接页。
    var synced by remember { mutableStateOf(false) }
    val stage = when {
        !controller.consentGranted -> AccountStage.CONSENT
        controller.overview != null || (synced && controller.connecting) -> AccountStage.DATA
        else -> AccountStage.CONNECT
    }
    SideEffect { synced = stage == AccountStage.DATA }
    // 断开时数据先清空，离场的那一页继续显示最后的内容。
    var latest by remember { mutableStateOf(controller.overview) }
    controller.overview?.let { latest = it }

    val delete = ToysMenuItem(
        "删除登录信息", danger = true,
        enabled = controller.selectedUid != null && !controller.connecting && !controller.scanning,
    ) { deleting = true }
    val revoke = ToysMenuItem("撤回同意") { controller.revokeConsent() }

    AnimatedContent(
        targetState = stage,
        transitionSpec = { toysShuttle(forward = targetState > initialState, reduced = reducedMotion) },
        modifier = modifier.fillMaxSize(),
        label = "account-stage",
    ) { shown ->
        when (shown) {
            AccountStage.CONSENT -> AccountConsent(controller::acceptConsent, onBack, bottomInset)
            AccountStage.CONNECT -> AccountConnect(
                controller, onBack, bottomInset, menu = listOf(delete, revoke),
                onOpenMod = { onOpenMarketMod(AccountCredentials.CredentialModId) },
                onOpenLoader = onOpenLoader,
            )
            AccountStage.DATA -> latest?.let { overview ->
                AccountData(controller, overview, onBack, bottomInset, menu = listOf(ToysMenuItem("断开连接", onClick = controller::disconnect), delete, revoke))
            }
        }
    }

    if (deleting) controller.selectedUid?.let { uid ->
        ConfirmDialog(
            title = "删除 UID $uid 的登录信息？",
            lines = listOf("只删除手机里导出的这一份，不影响你的游戏账号。", "之后再进一次游戏主界面，会重新导出。"),
            confirmLabel = "删除",
            danger = true,
            onConfirm = { deleting = false; controller.deleteSelectedCredential() },
            onDismiss = { deleting = false },
        )
    }
}

@Composable
private fun AccountConsent(onAccept: () -> Unit, onBack: (() -> Unit)?, bottomInset: Dp) {
    ToysPage(bottomInset) {
        ToysTopBar("我的账号", onBack = onBack, subtitle = "看等级、战绩、角色和好友，也能按 UID 查其他玩家。")
        ToysGroup {
            ToysRow("连接时会把游戏顶下线", subtitle = "同一个账号只能有一处在线，先退出游戏再连接。", subtitleMaxLines = 3)
            ToysRow("只查询，不改任何东西", subtitle = "直接连官方服务器读取数据。", subtitleMaxLines = 3)
            ToysRow("登录信息只留在手机上", subtitle = "由游戏里的模组导出，不会上传，也不会写进日志和诊断包。", subtitleMaxLines = 3)
        }
        ToysPrimaryButton("同意并继续", onAccept, Modifier.fullWidth())
    }
}

@Composable
private fun AccountConnect(
    controller: AccountController,
    onBack: (() -> Unit)?,
    bottomInset: Dp,
    menu: List<ToysMenuItem>,
    onOpenMod: () -> Unit,
    onOpenLoader: () -> Unit,
) {
    var guide by rememberSaveable { mutableStateOf(false) }
    val busy = controller.scanning || controller.connecting
    val credentials = controller.credentials
    val selected = credentials.firstOrNull { it.uid == controller.selectedUid }

    ToysPage(bottomInset) {
        ToysTopBar("我的账号", onBack = onBack) {
            ToysPillButton(if (controller.scanning) "读取中…" else "刷新", controller::refreshEnvironment, enabled = !busy, tonal = false)
            MoreMenu(menu, modifier = Modifier.offset(x = 12.dp))
        }
        controller.statusError?.let { MessageBanner(it, modifier = Modifier.fullWidth()) }

        controller.scanError?.let { BlockedGroup("读不到登录信息", it, "去加载器", onOpenLoader) }
        // 读取失败时不知道装没装，别说成「没装」。
        if (controller.scanError == null && !controller.scanning) when {
            !controller.credentialModInstalled ->
                BlockedGroup("先装一个模组", "登录信息由市场里的「获取账号凭据」导出。装好后进一次游戏主界面，再回到这里。", "去安装", onOpenMod)
            !controller.credentialModEnabled ->
                BlockedGroup("「获取账号凭据」已停用", "启用后进一次游戏主界面，再回到这里。", "启用", controller::enableCredentialMod)
            credentials.isEmpty() -> ToysGroup {
                ToysRow("还没有登录信息", subtitle = "打开游戏，登录并进到主界面，再回来点「刷新」。", subtitleMaxLines = 3)
            }
        }
        if (credentials.isNotEmpty()) ToysGroup(title = "选择账号") {
            credentials.forEach { item ->
                ToysChoiceRow(
                    "${item.uid}",
                    item.uid == controller.selectedUid,
                    { controller.selectUid(item.uid) },
                    subtitle = AccountModeNames.regionLabel(item.region) + if (item.jwtExpired) "，已过期，要重新进一次游戏主界面" else "",
                    enabled = !busy,
                )
            }
        }
        ToysGroup {
            ToysExpandableRow("怎么拿到登录信息", guide, { guide = it }) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "1. 装好加载器，再从市场安装「获取账号凭据」。",
                        "2. 打开游戏，登录并进到主界面，模组会自动导出。",
                        "3. 退出游戏，回到这里点「刷新」，再点「连接」。",
                        "国际服的登录信息大约一小时过期，过期后重新进一次主界面就行。",
                    ).forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
        if (credentials.isNotEmpty()) Column(Modifier.fullWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToysPrimaryButton(if (controller.connecting) "正在连接…" else "连接", controller::connect, enabled = !busy && selected != null)
            Text(
                "先退出游戏。连接会把正在玩的同一个账号顶下线。",
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
