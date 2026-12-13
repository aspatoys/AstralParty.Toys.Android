package com.hiynet.aspatoys.ui.mods

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntSize
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.motion.GlidingSurfaceColumn
import com.hiynet.aspatoys.ui.motion.MotionExpandable
import com.hiynet.aspatoys.ui.motion.MotionSprings
import com.hiynet.aspatoys.ui.motion.rotateOnExpand
import com.hiynet.aspatoys.ui.motion.shake
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.mods.ConfigField
import com.hiynet.aspatoys.data.mods.ConfigKind
import com.hiynet.aspatoys.data.mods.ModConfigText
import com.hiynet.aspatoys.data.mods.ModEntry
import com.hiynet.aspatoys.ui.components.ConfirmDialog
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonDetail

/**
 * 模组配置独立页面：表单改值 + 文本兜底。
 *
 * 保存时直接写模组目录里的 `config.json`（4.0.0 起唯一位置，旧版集中目录 `configs/` 已废弃），
 * 并原样保留注释与键顺序；加载器后台线程会重读配置，支持热重载的模组保存后立刻生效。
 */
@Composable
fun ModConfigScreen(
    controller: ModsController,
    state: ConfigEditorState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onDismiss() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val configRelativePath =
        (if (state.disabled) "disabled_mods" else "mods") + "/${state.modId}/config.json"

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // 顶部导航栏：返回按钮 + 模组标题 + 路径
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.path,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (state.dirty) {
                Pill(
                    text = "未保存",
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }

        if (state.loading) {
            SkeletonDetail()
            return@Column
        }

        state.error?.let {
            MessageBanner(
                text = it,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
            )
        }

        // 切换模式：表单 / 原始文本
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !state.rawMode,
                onClick = { controller.setConfigRawMode(false) },
                label = { Text("表单模式") },
                enabled = state.fields.isNotEmpty(),
            )
            FilterChip(
                selected = state.rawMode,
                onClick = { controller.setConfigRawMode(true) },
                label = { Text("原始 JSON") },
            )
        }

        // 详细内容区域
        if (state.rawMode) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        "JSON 源码编辑",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "直接编辑 $configRelativePath，保存前必须是合法的 JSON 对象。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = state.text,
                        onValueChange = controller::updateConfigText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 280.dp, max = 500.dp),
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp),
                        shape = RoundedCornerShape(12.dp),
                        label = { Text(configRelativePath) },
                    )
                }
            }
        } else {
            if (state.fields.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "该模组暂无可直接编辑的标量配置项，请切换至「原始 JSON」进行编辑。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                ConfigFieldAccordion(
                    modId = state.modId,
                    fields = state.fields,
                    onChange = controller::updateConfigField,
                )
            }

            if (state.uneditable.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.5f),
                ) {
                    Text(
                        "以下配置项包含复杂结构，需切换至「原始 JSON」修改：\n" + state.uneditable.joinToString("、"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }

        // 提示说明
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "保存后加载器会重新读这份配置，支持热重载的模组立即生效；其余模组下一局或下次启动生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 底部操作按钮栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = controller::saveConfig,
                enabled = state.dirty && !state.saving,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text(if (state.saving) "保存中…" else "保存并生效")
            }
            OutlinedButton(
                onClick = { controller.openConfig(placeholderEntry(state)) },
                enabled = !state.saving,
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("重新读取")
            }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { showDeleteConfirm = true },
                enabled = !state.saving && controller.deletingModId == null,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text("删除模组")
            }
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "删除模组「${state.title}」？",
            lines = listOf(
                "删除这个模组的文件，包括它目录里的 config.json。",
                "删除后不能撤销。只是暂时不想用的话，关掉模组开关就行。",
            ),
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                showDeleteConfirm = false
                controller.deleteMod(state.entry)
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }
}

@Deprecated("Use ModConfigScreen instead", ReplaceWith("ModConfigScreen(controller, state, onDismiss)"))
@Composable
fun ModConfigSheet(
    controller: ModsController,
    state: ConfigEditorState,
    onDismiss: () -> Unit,
) = ModConfigScreen(controller = controller, state = state, onDismiss = onDismiss)

/** 重新读取用：只需要 Id 与显示名，走一遍 [ModsController.openConfig] 的加载流程。 */
private fun placeholderEntry(state: ConfigEditorState) = ModEntry(
    name = state.modId,
    fileName = "${state.modId}.dll",
    directoryName = state.modId,
    sizeBytes = 0,
    modifiedEpochMs = 0,
    displayName = state.title,
)

/**
 * 表单字段手风琴（demo-09）：所有字段放在一张卡里，当前展开的那一行身后有一块游走高亮底板，
 * 换一行展开时底板弹簧滑过去并拉伸到新行的高度。
 *
 * 收起的行只露一行说明预览，展开后显示完整说明（四语言 `_comments` 有时很长）。
 * 点行、或者点进这一行的输入框，都会展开它；默认展开第一个带说明的字段。
 */
@Composable
private fun ConfigFieldAccordion(
    modId: String,
    fields: List<ConfigField>,
    onChange: (ConfigField, String) -> Unit,
) {
    // 只跟模组绑定：字段列表每改一个值都会重新解析出新对象，不能拿它当 key。
    var openKey by remember(modId) {
        mutableStateOf(fields.firstOrNull { it.description.isNotBlank() }?.key)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        GlidingSurfaceColumn(
            selectedKey = openKey,
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            fields.forEach { field ->
                val open = openKey == field.key
                ConfigFieldRow(
                    field = field,
                    open = open,
                    onToggle = { openKey = if (open) null else field.key },
                    onFocused = { openKey = field.key },
                    onChange = { token -> onChange(field, token) },
                    modifier = Modifier.highlightAnchor(field.key),
                )
            }
        }
    }
}

/**
 * 一个配置字段。
 *
 * 数字字段敲出不是数字的内容时（demo-02）：输入框横向阻尼抖一下、边框转红，下方弹出红色胶囊
 * 「需要数字 · 未写入」；改回合法数字后胶囊收起。非法内容本来就不会写进配置（见 onValueChange），
 * 这里只是把「为什么没生效」说出来。抖动只在「合法 → 非法」那一下触发，继续敲不会一直抖。
 */
@Composable
private fun ConfigFieldRow(
    field: ConfigField,
    open: Boolean,
    onToggle: () -> Unit,
    onFocused: () -> Unit,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 草稿只跟字段名绑定。模型值会随输入实时变化，拿它当 remember 的 key
    // 会让每敲一个字都重建草稿（光标跳到末尾、输入被打断）。
    var draft by remember(field.key) { mutableStateOf(field.display) }
    // 只有外部改动（重新读取、切换模组）才回灌；自己敲进去的值读回来与草稿一致，
    // 不会覆盖正在输入的内容。
    LaunchedEffect(field.key, field.display) {
        if (field.display != draft) draft = field.display
    }
    val invalid = field.kind == ConfigKind.NUMBER && draft.trim().toDoubleOrNull() == null
    var shakes by remember(field.key) { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = field.key,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            when (field.kind) {
                ConfigKind.BOOLEAN -> Switch(
                    checked = field.token.equals("true", ignoreCase = true),
                    onCheckedChange = { checked -> onChange(if (checked) "true" else "false") },
                )

                ConfigKind.NUMBER, ConfigKind.TEXT -> OutlinedTextField(
                    value = draft,
                    onValueChange = { typed ->
                        val wasValid = draft.trim().toDoubleOrNull() != null
                        draft = typed
                        if (field.kind == ConfigKind.NUMBER) {
                            if (typed.trim().toDoubleOrNull() != null) onChange(typed.trim())
                            else if (wasValid) shakes++
                        } else {
                            onChange(ModConfigText.quote(typed))
                        }
                    },
                    singleLine = true,
                    isError = invalid,
                    modifier = Modifier
                        .width(140.dp)
                        .shake(shakes)
                        .onFocusChanged { if (it.isFocused) onFocused() },
                    shape = RoundedCornerShape(10.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (field.kind == ConfigKind.NUMBER) KeyboardType.Number else KeyboardType.Text,
                    ),
                )

                ConfigKind.OTHER -> Text(
                    text = field.token,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = scheme.onSurfaceVariant,
                )
            }
            if (field.description.isNotBlank()) {
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_right),
                    contentDescription = if (open) "收起说明" else "展开说明",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(18.dp)
                        .rotateOnExpand(open, degrees = 90f),
                )
            }
        }

        InvalidNumberPill(visible = invalid)

        if (field.description.isNotBlank()) {
            // 收起时一行预览，展开时完整说明；两块一收一放，高度跟着弹簧过渡。
            MotionExpandable(expanded = !open) {
                Text(
                    text = field.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            MotionExpandable(expanded = open) {
                Text(
                    text = field.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 「需要数字 · 未写入」态变胶囊：出现时从 0.84 弹到原大（demo-02 Verified 胶囊的 bouncy 弹簧），
 * 收起时缩回淡出。减弱动画时直接显隐，颜色文字照常。
 */
@Composable
private fun InvalidNumberPill(visible: Boolean) {
    val reduced = rememberReducedMotion()
    AnimatedVisibility(
        visible = visible,
        enter = if (reduced) EnterTransition.None else
            expandVertically(MotionSprings.Smooth.spec(IntSize(1, 1)), expandFrom = Alignment.Top) +
                scaleIn(MotionSprings.Bouncy.spec(), initialScale = 0.84f, transformOrigin = TransformOrigin(0f, 0.5f)) +
                fadeIn(MotionSprings.Bouncy.spec()),
        exit = if (reduced) ExitTransition.None else
            shrinkVertically(MotionSprings.Smooth.spec(IntSize(1, 1)), shrinkTowards = Alignment.Top) +
                scaleOut(MotionSprings.Smooth.spec(), targetScale = 0.84f, transformOrigin = TransformOrigin(0f, 0.5f)) +
                fadeOut(MotionSprings.Smooth.spec()),
        label = "config-invalid-pill",
    ) {
        Pill(
            text = "需要数字 · 未写入",
            container = MaterialTheme.colorScheme.errorContainer,
            content = MaterialTheme.colorScheme.onErrorContainer,
        )
    }
}
