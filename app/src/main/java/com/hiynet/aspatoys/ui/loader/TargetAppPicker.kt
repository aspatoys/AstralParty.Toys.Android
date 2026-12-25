package com.hiynet.aspatoys.ui.loader

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.apps.InstalledAppRepository
import com.hiynet.aspatoys.data.apps.InstalledAppsAccess
import com.hiynet.aspatoys.data.apps.TargetApp
import com.hiynet.aspatoys.data.apps.TargetApps
import com.hiynet.aspatoys.ui.components.Snackbars
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysSearchField
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.toysInset
import com.hiynet.cesiumloader.core.AndroidPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 选择目标游戏。
 *
 * 直接展示系统里**全部已安装应用**（`QUERY_ALL_PACKAGES`），并把可能是目标游戏的条目依次置顶；
 * 找不到还能搜索、从文件夹选或手动写包名 —— 渠道服包名事先未知，任何一层都不把用户堵死。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TargetAppPicker(
    visible: Boolean,
    currentPackage: String,
    repository: InstalledAppRepository,
    onSelect: (String) -> Unit,
    onPickFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (!visible) return
    var manual by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("选择目标游戏", style = MaterialTheme.typography.titleLarge)
            Text(
                "一次只管理一个游戏，不同渠道服的模组互不影响。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TargetAppList(
                repository = repository,
                currentPackage = currentPackage,
                onSelect = onSelect,
                modifier = Modifier.fillMaxWidth().weight(1f),
                footer = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToysPillButton("从文件夹选", onPickFolder)
                        ToysPillButton("手动输入包名", { manual = true }, tonal = false)
                    }
                },
            )
        }
    }
    if (manual) {
        ManualPackageDialog(
            initial = currentPackage,
            onConfirm = { manual = false; onSelect(it) },
            onDismiss = { manual = false },
        )
    }
}

/**
 * 应用列表本体（弹层和首次引导共用）。[modifier] 必须有确定高度（`weight` / `fillMaxHeight`），
 * 里面是一个 `LazyColumn`。
 *
 * [autoRequestPermission] 为 true（首次安装引导流程）时，若当前系统要求「读取应用列表」运行时权限且尚未授予，
 * 会自动触发一次系统授权弹窗；未获权限或列表疑似被系统限制时会展示一键申请/跳转设置横幅，返回后自动重扫。
 */
@Composable
fun TargetAppList(
    repository: InstalledAppRepository,
    currentPackage: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    autoRequestPermission: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var apps by remember { mutableStateOf(repository.snapshot()) }
    var loading by remember { mutableStateOf(apps == null) }
    var query by remember { mutableStateOf("") }
    var permissionStatus by remember { mutableStateOf(InstalledAppsAccess.inspect(context)) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var autoRequested by rememberSaveable { mutableStateOf(false) }
    var requestedAtLeastOnce by rememberSaveable { mutableStateOf(false) }
    var pendingManualRequest by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        requestedAtLeastOnce = true
        val wasManual = pendingManualRequest
        pendingManualRequest = false
        permissionStatus = InstalledAppsAccess.inspect(context)
        if (granted) {
            loading = true
            refreshTick++
        } else if (wasManual && !InstalledAppsAccess.shouldShowRationale(context)) {
            if (!InstalledAppsAccess.openPermissionSettings(context)) {
                Snackbars.show("没能打开系统权限页，请到系统设置 → 应用管理里开启「读取应用列表」。")
            }
        }
    }

    LaunchedEffect(autoRequestPermission) {
        if (autoRequestPermission && !autoRequested && permissionStatus == InstalledAppsAccess.Status.NEEDS_RUNTIME_REQUEST) {
            autoRequested = true
            permissionLauncher.launch(InstalledAppsAccess.PermissionGetInstalledApps)
        }
    }

    // 用户从系统权限设置页返回后，自动复查权限并重新枚举应用列表。
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = InstalledAppsAccess.inspect(context)
                val restricted = apps?.let { InstalledAppsAccess.isListLikelyRestricted(it) } == true
                if (updated != permissionStatus || restricted) {
                    permissionStatus = updated
                    refreshTick++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(refreshTick) {
        // 有缓存就先画出来，再后台对齐一次；没有就转圈等第一次枚举。
        val fresh = withContext(Dispatchers.IO) { runCatching { repository.refresh() }.getOrNull() }
        if (fresh != null) apps = fresh
        permissionStatus = InstalledAppsAccess.inspect(context)
        loading = false
    }

    val listRestricted = !loading && apps != null && InstalledAppsAccess.isListLikelyRestricted(apps.orEmpty())
    val showPermissionBanner = permissionStatus != InstalledAppsAccess.Status.GRANTED || listRestricted
    val visible = remember(apps, query) { TargetApps.visible(apps.orEmpty(), query) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (showPermissionBanner) {
            val canRuntime = permissionStatus == InstalledAppsAccess.Status.NEEDS_RUNTIME_REQUEST &&
                (!requestedAtLeastOnce || InstalledAppsAccess.shouldShowRationale(context))
            AppListPermissionBanner(
                canRuntimeRequest = canRuntime,
                onRequest = {
                    if (canRuntime) {
                        pendingManualRequest = true
                        permissionLauncher.launch(InstalledAppsAccess.PermissionGetInstalledApps)
                    } else if (!InstalledAppsAccess.openPermissionSettings(context)) {
                        Snackbars.show("没能打开系统权限页，请到系统设置 → 应用管理里开启「读取应用列表」。")
                    }
                },
            )
        }
        ToysSearchField(query, { query = it }, "搜索应用名或包名", onPanel = true)
        when {
            loading -> Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
                Text("正在读取已安装应用…", style = MaterialTheme.typography.bodySmall)
            }

            visible.isEmpty() -> Text(
                "没有找到匹配的应用，试试换个关键词。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            else -> Text(
                "共 ${apps?.size ?: 0} 个应用，可能是游戏的已置顶",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(visible, key = { it.packageName }) { app ->
                TargetAppRow(
                    app = app,
                    repository = repository,
                    selected = app.packageName == currentPackage,
                    onSelect = onSelect,
                )
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun AppListPermissionBanner(
    canRuntimeRequest: Boolean,
    onRequest: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ToysShape.Medium)
            .background(scheme.tertiaryContainer)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "未获得「读取应用列表」权限",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onTertiaryContainer,
            )
            Text(
                "没有此权限时可能看不到已安装的吉星派对，请先授权读取手机应用列表。",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onTertiaryContainer.copy(alpha = 0.85f),
            )
        }
        ToysPillButton(if (canRuntimeRequest) "去授权" else "权限设置", onRequest)
    }
}

@Composable
private fun TargetAppRow(
    app: TargetApp,
    repository: InstalledAppRepository,
    selected: Boolean,
    onSelect: (String) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val icon = rememberAppIcon(repository, app.packageName)
    val unsure = !app.installed || (selected && !app.knownChannel)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(ToysShape.Medium)
            .background(if (selected) scheme.secondaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton) { onSelect(app.packageName) }
            .heightIn(min = 60.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(38.dp).toysInset(ToysShape.Small)) {
            if (icon != null) Image(bitmap = icon, contentDescription = null, modifier = Modifier.fillMaxSize().padding(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(app.displayLabel, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val state = targetState(app, selected)
            if (state.isNotEmpty()) Text(
                state,
                style = MaterialTheme.typography.bodySmall,
                color = if (unsure) scheme.error else scheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = scheme.primary, modifier = Modifier.size(22.dp))
    }
}

/** 这个应用要留意什么；都正常就不写。列表里大多数应用都不是游戏，所以选中了才提醒「不认识的渠道」。 */
internal fun targetState(app: TargetApp, selected: Boolean): String = listOfNotNull(
    if (app.installed) null else "没有安装",
    if (app.hasLoader) "已装加载器" else null,
    if (selected && app.installed && !app.knownChannel) "不认识的渠道" else null,
).joinToString("，")

/**
 * 列表里没有（比如还没装出包名、或者被系统的可见性规则挡住）时的最后一条路。
 *
 * 填了内容按钮就可点：包名不合法时不提交，输入框横向抖一下、提示变成红色错误胶囊（demo-02）。
 */
@Composable
private fun ManualPackageDialog(
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(if (AndroidPaths.isValidPackageName(initial)) initial else "") }
    var rejected by remember { mutableStateOf(false) }
    var rejectCount by remember { mutableIntStateOf(0) }
    val trimmed = value.trim()
    val valid = AndroidPaths.isValidPackageName(trimmed)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动输入包名") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        rejected = false
                    },
                    label = { Text("包名") },
                    singleLine = true,
                    isError = rejected,
                    placeholder = { Text("com.feimo.astralparty") },
                    modifier = Modifier.fillMaxWidth().shake(rejectCount),
                )
                ErrorCapsule(if (rejected) "包名要像 com.example.game 这样，不能是本应用自己。" else null)
                if (!rejected) {
                    Text(
                        if (trimmed.isEmpty()) "例如 com.feimo.astralparty 或某个渠道服的包名。"
                        else if (valid) "将把加载器装到 $trimmed。"
                        else "包名要像 com.example.game 这样，不能是本应用自己。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (valid) {
                        onConfirm(trimmed)
                    } else {
                        rejected = true
                        rejectCount++
                    }
                },
                enabled = trimmed.isNotEmpty(),
            ) { Text("使用这个包名") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
internal fun rememberAppIcon(repository: InstalledAppRepository, packageName: String): ImageBitmap? =
    remember(packageName) { runCatching { repository.icon(packageName)?.toImageBitmap() }.getOrNull() }

/** Drawable → Compose 位图；图标一律是自适应图标，按实际尺寸画一遍就行。 */
private fun Drawable.toImageBitmap(): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null) return bitmap.asImageBitmap()
    val width = intrinsicWidth.takeIf { it > 0 } ?: DefaultIconSize
    val height = intrinsicHeight.takeIf { it > 0 } ?: DefaultIconSize
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bitmap.asImageBitmap()
}

private const val DefaultIconSize = 96
