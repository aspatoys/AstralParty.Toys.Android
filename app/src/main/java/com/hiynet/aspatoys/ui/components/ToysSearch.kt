package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.R
import com.hiynet.aspatoys.ui.theme.ToysShape
import com.hiynet.aspatoys.ui.theme.rowHighlight
import com.hiynet.aspatoys.ui.theme.toysPressFeedback

/** 页面里的搜索框：面板底色，没有描边，有字时行尾是清空。[onSearch] 在按下键盘上的搜索键时调用。 */
@Composable
fun ToysSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
    /** 放在面板里时换成浅灰底，不然和面板同色看不出边界。 */
    onPanel: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    val focus = LocalFocusManager.current
    val scheme = MaterialTheme.colorScheme
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        shape = ToysShape.Medium,
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = if (value.isEmpty()) null else ({ ToysIconButton(R.drawable.ic_close, "清空搜索", { onValueChange("") }) }),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(
            onSearch = {
                onSearch()
                focus.clearFocus()
            },
        ),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = if (onPanel) scheme.rowHighlight else scheme.surfaceContainerLow,
            unfocusedContainerColor = if (onPanel) scheme.rowHighlight else scheme.surfaceContainerLow,
            unfocusedBorderColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

/** 点开是菜单的筛选按钮，当前选中的写在上面。[active] 表示正在过滤，换成主题色。 */
@Composable
fun ToysFilterButton(label: String, description: String, active: Boolean, items: List<ToysMenuItem>) {
    var open by remember { mutableStateOf(false) }
    val interactions = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    val content = if (active) scheme.onSecondaryContainer else scheme.onSurface
    Box {
        Row(
            Modifier
                .toysPressFeedback(interactions)
                .clip(ToysShape.Small)
                .background(if (active) scheme.secondaryContainer else scheme.surfaceContainerLow)
                .clickable(interactions, indication = null, role = Role.DropdownList) { open = true }
                .semantics(mergeDescendants = true) { contentDescription = "$description：$label" }
                .heightIn(min = 40.dp)
                .padding(start = 14.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
            Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
        }
        ToysMenu(open = open, onDismiss = { open = false }, items = items)
    }
}

/** 开关式的筛选按钮，和 [ToysFilterButton] 排在一起，样子一致。 */
@Composable
fun ToysFilterToggle(label: String, selected: Boolean, onSelectedChange: (Boolean) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .toysPressFeedback(interactions)
            .clip(ToysShape.Small)
            .background(if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow)
            .toggleable(selected, interactions, indication = null, role = Role.Checkbox, onValueChange = onSelectedChange)
            .heightIn(min = 40.dp)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onSecondaryContainer else scheme.onSurface,
            maxLines = 1,
        )
    }
}
