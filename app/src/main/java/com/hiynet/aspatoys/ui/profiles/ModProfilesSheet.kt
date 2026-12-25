package com.hiynet.aspatoys.ui.profiles

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.data.profiles.ModProfile
import com.hiynet.aspatoys.ui.components.MessageBanner
import com.hiynet.aspatoys.ui.components.MoreMenu
import com.hiynet.aspatoys.ui.components.Pill
import com.hiynet.aspatoys.ui.components.SkeletonList
import com.hiynet.aspatoys.ui.components.ToysBottomSheet
import com.hiynet.aspatoys.ui.components.ToysFilterToggle
import com.hiynet.aspatoys.ui.components.ToysGroup
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysMenuItem
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.components.ToysPrimaryButton
import com.hiynet.aspatoys.ui.components.ToysRow
import com.hiynet.aspatoys.ui.components.ToysSwitchRow
import com.hiynet.aspatoys.ui.components.ToysTopBar
import com.hiynet.aspatoys.ui.components.rememberReducedMotion
import com.hiynet.aspatoys.ui.format.Formats
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.motion.toysShuttle
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import java.time.Instant

/** 模组方案面板，挂在外壳上：概览和模组页都从这里切换。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModProfilesSheet(profiles: ModProfilesController) {
    val step = profiles.step ?: return
    ToysBottomSheet(
        onDismissRequest = profiles::close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { !profiles.working }),
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        BackHandler(onBack = profiles::back)
        ModProfilesContent(profiles, step)
    }
}

@Composable
internal fun ModProfilesContent(profiles: ModProfilesController, step: ProfileStep) {
    val reduced = rememberReducedMotion()
    AnimatedContent(
        targetState = step,
        // 对比结果填进来时原地更新，不当成换页。
        contentKey = { it::class },
        transitionSpec = { toysShuttle(forward = targetState != ProfileStep.Library, reduced = reduced) },
        label = "profile-step",
    ) { shown ->
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (shown) {
                ProfileStep.Library -> LibraryStep(profiles)
                is ProfileStep.Review -> ReviewStep(profiles, shown)
                is ProfileStep.Naming -> NamingStep(profiles, shown.renaming)
            }
        }
    }
}

// ============================== 方案列表 ==============================

@Composable
private fun LibraryStep(profiles: ModProfilesController) {
    val library = profiles.library
    var exporting by remember { mutableStateOf<ModProfile?>(null) }
    val pickPackage = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(profiles::import) }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val profile = exporting
        exporting = null
        if (uri != null && profile != null) profiles.export(profile, uri)
    }
    ToysTopBar("模组方案", subtitle = "把现在的开关和配置存成一套，以后一键切回来。") {
        ToysPillButton("导入", { pickPackage.launch(arrayOf("*/*")) }, enabled = !profiles.working, tonal = false)
    }
    profiles.error?.let { MessageBanner(it) }
    if (library.profiles.isNotEmpty()) ToysGroup {
        library.profiles.forEach { profile ->
            ProfileRow(
                profile = profile,
                active = profile.name == profiles.active?.name,
                changed = profiles.activeChanged,
                enabled = !profiles.working,
                onOpen = { profiles.review(profile) },
                menu = listOf(
                    ToysMenuItem("更新成现在的状态", enabled = profiles.available) { profiles.save(profile.name, profile.includesConfigs) },
                    ToysMenuItem("改名") { profiles.naming(profile.name) },
                    ToysMenuItem("导出") {
                        exporting = profile
                        saveAs.launch(profiles.fileName(profile))
                    },
                    ToysMenuItem("删除", danger = true) { profiles.delete(profile) },
                ),
            )
        }
    }
    ToysGroup {
        ToysRow("把现在的状态存成方案", icon = R.drawable.ic_add, enabled = profiles.available && !profiles.working, onClick = { profiles.naming() })
        library.previous?.let { previous ->
            ToysRow(
                "退回上次切换之前",
                subtitle = profileTime(previous).takeIf { it.isNotEmpty() }?.let { "$it 的开关和配置" },
                icon = R.drawable.ic_sticker_recent,
                enabled = profiles.available && !profiles.working,
                onClick = { profiles.review(previous) },
            )
        }
    }
}

@Composable
private fun ToysGroupScope.ProfileRow(
    profile: ModProfile,
    active: Boolean,
    changed: Boolean,
    enabled: Boolean,
    onOpen: () -> Unit,
    menu: List<ToysMenuItem>,
) {
    val scheme = MaterialTheme.colorScheme
    ToysRow(
        title = profile.name,
        key = "profile:${profile.name}",
        subtitle = "启用 ${profile.enabledCount} 个，停用 ${profile.mods.size - profile.enabledCount} 个",
        enabled = enabled,
        onClick = onOpen,
        trailing = {
            if (active) {
                if (changed) Pill("有改动", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                else Pill("正在用", scheme.primaryContainer, scheme.onPrimaryContainer)
            }
            MoreMenu(menu, label = "「${profile.name}」的更多操作", modifier = Modifier.offset(x = 8.dp))
        },
    )
}

internal fun profileTime(profile: ModProfile): String =
    runCatching { Formats.dateTime(Instant.parse(profile.updatedAt.ifBlank { profile.createdAt }).toEpochMilli()) }.getOrDefault("")

// ============================== 切换之前 ==============================

@Composable
private fun ReviewStep(profiles: ModProfilesController, step: ProfileStep.Review) {
    val plan = step.plan
    var withConfigs by rememberSaveable(step.profile.name) { mutableStateOf(true) }
    ToysTopBar("切换到「${step.profile.name}」", onBack = profiles::back)
    profiles.error?.let { MessageBanner(it) }
    if (plan == null) {
        if (profiles.error == null) SkeletonList(count = 2)
        return
    }
    val nothing = plan.isEmpty || (plan.enable.isEmpty() && plan.disable.isEmpty() && !withConfigs)
    ToysGroup {
        if (plan.isEmpty) ToysRow("和现在一样，没有要改的")
        if (plan.enable.isNotEmpty()) NamesRow("启用 ${plan.enable.size} 个", plan.enable.map { it.shownName })
        if (plan.disable.isNotEmpty()) NamesRow("停用 ${plan.disable.size} 个", plan.disable.map { it.shownName })
        if (plan.configs.isNotEmpty()) ToysSwitchRow(
            title = "换回 ${plan.configs.size} 个模组的配置",
            key = "configs",
            subtitle = names(plan.configs.map { it.first.shownName }),
            subtitleMaxLines = 4,
            checked = withConfigs,
            onCheckedChange = { withConfigs = it },
            enabled = !profiles.working,
        )
        if (plan.missing.isNotEmpty()) NamesRow("没装 ${plan.missing.size} 个，会跳过", plan.missing)
    }
    if (!nothing) Text(
        "方案里没有的模组保持不变。重启游戏后生效。",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
    if (nothing) ToysPrimaryButton("知道了", profiles::back)
    else ToysPrimaryButton(if (profiles.working) "正在切换…" else "切换", { profiles.apply(withConfigs) }, enabled = !profiles.working && profiles.available)
}

@Composable
private fun ToysGroupScope.NamesRow(title: String, list: List<String>) = ToysRow(title, subtitle = names(list), subtitleMaxLines = 4)

private fun names(list: List<String>): String = list.joinToString("、")

// ============================== 起名字 ==============================

@Composable
private fun NamingStep(profiles: ModProfilesController, renaming: String?) {
    var name by rememberSaveable(renaming) { mutableStateOf(renaming ?: profiles.suggestedName()) }
    var configs by rememberSaveable { mutableStateOf(true) }
    var problem by remember { mutableStateOf<String?>(null) }
    var shakes by remember { mutableIntStateOf(0) }
    LaunchedEffect(name) { problem = null }

    fun submit() {
        problem = profiles.nameProblem(name, renaming)
        when {
            problem != null -> shakes++
            renaming == null -> profiles.save(name, configs)
            else -> profiles.rename(renaming, name)
        }
    }
    ToysTopBar(if (renaming == null) "存成新方案" else "改名", onBack = profiles::back)
    profiles.error?.let { MessageBanner(it) }
    Column {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            isError = problem != null,
            shape = ToysShape.Medium,
            label = { Text("方案名") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth().shake(shakes),
        )
        ErrorCapsule(problem)
    }
    if (renaming == null) ToysGroup {
        ToysSwitchRow("连配置一起存", configs, { configs = it }, subtitle = "切换时把每个模组的设置也换回来。")
    }
    ToysPrimaryButton(if (profiles.working) "正在保存…" else "保存", ::submit, enabled = !profiles.working)
}

// ============================== 概览上的快捷切换 ==============================

/** 概览页的方案条：点哪套就看哪套会改什么。还没有方案时，只有一行「存成方案」。 */
@Composable
fun ProfileStrip(profiles: ModProfilesController, enabled: Boolean) {
    if (!profiles.available) return
    val library = profiles.library
    if (library.profiles.isEmpty()) {
        ToysGroup {
            ToysRow(
                "存一套模组方案",
                subtitle = "把现在的开关和配置存下来，以后一键切换。",
                icon = R.drawable.ic_sticker_star,
                enabled = enabled,
                onClick = { profiles.open(ProfileStep.Naming()) },
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "模组方案",
                Modifier.weight(1f).padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelMedium.onPage(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ToysPillButton("管理", { profiles.open() }, tonal = false)
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 正在用的排在最前，不用滑过去才知道现在是哪套。
            library.profiles.sortedByDescending { it.name == profiles.active?.name }.forEach { profile ->
                val current = profile.name == profiles.active?.name
                ToysFilterToggle(
                    if (current && profiles.activeChanged) "${profile.name}（有改动）" else profile.name,
                    selected = current,
                ) { if (enabled) profiles.review(profile, direct = true) }
            }
        }
    }
}
