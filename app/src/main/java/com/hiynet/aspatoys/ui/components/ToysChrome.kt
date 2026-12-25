package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.motion.RollingReel
import com.hiynet.aspatoys.ui.theme.LocalGlass
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.onPage
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/**
 * 页面顶栏：标题在左，图标按钮在右。
 *
 * 传 [onBack] 就是二级页面：左边多一个返回键，标题小一号。
 * [subtitle] 只写进这一页前必须知道的事，会放在标题下面单独一行。
 */
@Composable
fun ToysTopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                // 图标按钮有 12dp 的内边距，往左让一点，箭头才和下面的面板左边对齐。
                ToysIconButton(R.drawable.ic_arrow_back, "返回", onBack, Modifier.offset(x = (-12).dp))
            }
            Text(
                title,
                style = (if (onBack != null) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium).onPage(),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .offset(x = if (onBack != null) (-8).dp else 0.dp)
                    .semantics { heading() },
            )
            actions()
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.onPage(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

/** 顶栏里的图标按钮，触控区 48dp。[label] 给读屏用，必须写清楚动作。 */
@Composable
fun ToysIconButton(
    icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Icon(painterResource(icon), contentDescription = label)
    }
}

/**
 * 页面的主按钮，通栏，一页最多一个。
 *
 * 文字变化时上下滚动（demo-10），用来表现「下一步换了」，例如「注入游戏」变成「启动游戏」。
 */
@Composable
fun ToysPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .toysPressFeedback(interactions)
            // 滚动时新旧两段文字同时在树里，读屏只读新的。
            .semantics { this.text = AnnotatedString(text) },
        enabled = enabled,
        shape = ToysShape.Medium,
        interactionSource = interactions,
    ) {
        RollingReel(
            targetState = text,
            modifier = Modifier.clearAndSetSemantics { },
            contentAlignment = Alignment.Center,
            label = "primary-action",
        ) { shown ->
            Text(shown, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 行尾的小按钮（更新、安装、检查更新）。[tonal] 为 false 时没有底色，用于次要动作。 */
@Composable
fun ToysPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tonal: Boolean = true,
) {
    val interactions = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = modifier.toysPressFeedback(interactions),
        enabled = enabled,
        shape = ToysShape.Small,
        colors = if (tonal) {
            ButtonDefaults.buttonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)
        } else {
            // 有背景图时垫一层面板色，写在图上也看得清。
            ButtonDefaults.textButtonColors(containerColor = if (LocalGlass.current != null) scheme.surfaceContainerLow else Color.Transparent)
        },
        contentPadding = PaddingValues(horizontal = 14.dp),
        interactionSource = interactions,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

/** 二级页右上角的「刷新」。 */
@Composable
fun RefreshAction(busy: Boolean, onRefresh: () -> Unit) = ToysPillButton("刷新", onRefresh, enabled = !busy, tonal = false)
