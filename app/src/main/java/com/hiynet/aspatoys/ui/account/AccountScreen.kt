package com.hiynet.aspatoys.ui.account

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.hiynet.aspatoys.ui.components.InfoLine
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.ToysAlertDialog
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
import com.hiynet.aspatoys.ui.theme.onPage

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
    var showTutorial by rememberSaveable { mutableStateOf(false) }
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
    val tutorialItem = ToysMenuItem("获取登录信息教程") { showTutorial = true }
    val revoke = ToysMenuItem("撤回同意") { controller.revokeConsent() }
    val openCredentialMod = { onOpenMarketMod(AccountCredentials.CredentialModId) }

    AnimatedContent(
        targetState = stage,
        transitionSpec = { toysShuttle(forward = targetState > initialState, reduced = reducedMotion) },
        modifier = modifier.fillMaxSize(),
        label = "account-stage",
    ) { shown ->
        when (shown) {
            AccountStage.CONSENT -> AccountConsent(controller::acceptConsent, onBack, bottomInset)
            AccountStage.CONNECT -> AccountConnect(
                controller, onBack, bottomInset, menu = listOf(tutorialItem, delete, revoke),
                onOpenMod = openCredentialMod,
                onOpenLoader = onOpenLoader,
            )
            AccountStage.DATA -> latest?.let { overview ->
                AccountData(
                    controller, overview, onBack, bottomInset,
                    menu = listOf(tutorialItem, ToysMenuItem("断开连接", onClick = controller::disconnect), delete, revoke),
                )
            }
        }
    }

    if (showTutorial) {
        AccountTutorialDialog(
            controller = controller,
            onOpenMod = {
                showTutorial = false
                openCredentialMod()
            },
            onOpenLoader = {
                showTutorial = false
                onOpenLoader()
            },
            onDismiss = { showTutorial = false },
        )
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
    var guideOverride by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val busy = controller.scanning || controller.connecting
    val credentials = controller.credentials
    val selected = credentials.firstOrNull { it.uid == controller.selectedUid }
    val guideExpanded = guideOverride ?: (!controller.scanning && credentials.isEmpty())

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
            ToysExpandableRow("获取登录信息详细教程", guideExpanded, { guideOverride = it }) {
                AccountTutorialBody(
                    controller = controller,
                    busy = busy,
                    onOpenMod = onOpenMod,
                    onOpenLoader = onOpenLoader,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                )
            }
        }
        if (credentials.isNotEmpty()) Column(Modifier.fullWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ToysPrimaryButton(if (controller.connecting) "正在连接…" else "连接", controller::connect, enabled = !busy && selected != null)
            Text(
                "先退出游戏。连接会把正在玩的同一个账号顶下线。",
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodySmall.onPage(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AccountTutorialBody(
    controller: AccountController,
    busy: Boolean,
    onOpenMod: () -> Unit,
    onOpenLoader: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val installStatus = when {
        controller.scanning -> "读取中…"
        controller.scanError != null -> "需先授权访问"
        controller.credentialModInstalled ->
            if (controller.credentialModVersion.isNotBlank()) "已安装（v${controller.credentialModVersion}）" else "已安装"
        else -> "未安装"
    }
    val enableStatus = when {
        controller.scanning -> "读取中…"
        controller.scanError != null -> "需先授权访问"
        !controller.credentialModInstalled -> "未安装"
        controller.credentialModEnabled -> "已启用"
        else -> "已停用"
    }
    val credStatus = when {
        controller.scanning -> "读取中…"
        controller.credentials.isEmpty() -> "暂未找到"
        else -> "已导出 ${controller.credentials.size} 个账号"
    }
    val credPath = "${controller.credentialDirectoryPath}/<UID>/${AccountCredentials.FileName}"

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            InfoLine("「获取账号凭据」模组", installStatus)
            InfoLine("模组启用状态", enableStatus)
            InfoLine("本机登录信息", credStatus)
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("操作步骤", style = MaterialTheme.typography.labelLarge)
            listOf(
                "1. 确认加载器已就绪：先在「概览」或「加载器」页完成 Shizuku / Root 授权、加载器安装与游戏注入。",
                "2. 安装并启用「获取账号凭据」：点下方按钮直达市场对应模组页面完成安装，并在模组列表保持启用状态。",
                "3. 进游戏主界面自动导出：打开游戏登录账号，进入大厅主界面停留几秒，模组会自动写出凭据文件。",
                "4. 退出游戏后刷新并连接：完全退出游戏（避免顶号），回到本页点右上角「刷新」，选中账号后点击「连接」即可查看角色胜率、好友、战绩及按 UID 查玩家。",
            ).forEach { step ->
                Text(step, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("保存位置与注意事项", style = MaterialTheme.typography.labelLarge)
            Text(
                "凭据仅保存在本机目录：$credPath（绝不上传，也不会写入诊断日志）。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Text(
                "· 国际服登录凭据（JWT）约 1 小时后过期，过期后重新进一次游戏主界面即可自动刷新。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
            Text(
                "· 使用渠道服或共存版时，请先在「概览」页顶部切换到对应游戏包名。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToysPillButton(
                if (controller.credentialModInstalled) "查看「获取账号凭据」模组页" else "前往安装「获取账号凭据」",
                onOpenMod,
            )
            if (controller.credentialModInstalled && !controller.credentialModEnabled) {
                ToysPillButton("启用模组", controller::enableCredentialMod, enabled = !busy)
            }
            ToysPillButton("去加载器页", onOpenLoader, tonal = false)
        }
    }
}

@Composable
private fun AccountTutorialDialog(
    controller: AccountController,
    onOpenMod: () -> Unit,
    onOpenLoader: () -> Unit,
    onDismiss: () -> Unit,
) {
    ToysAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("获取登录信息教程") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                AccountTutorialBody(
                    controller = controller,
                    busy = controller.scanning || controller.connecting,
                    onOpenMod = onOpenMod,
                    onOpenLoader = onOpenLoader,
                )
            }
        },
        confirmButton = {
            Button(onClick = onOpenMod) {
                Text(if (controller.credentialModInstalled) "查看模组页" else "前往安装模组")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        },
    )
}
