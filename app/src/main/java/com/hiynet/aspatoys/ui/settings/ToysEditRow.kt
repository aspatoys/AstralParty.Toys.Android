package com.hiynet.aspatoys.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hiynet.aspatoys.ui.components.ToysExpandableRow
import com.hiynet.aspatoys.ui.components.ToysGroupScope
import com.hiynet.aspatoys.ui.components.ToysPillButton
import com.hiynet.aspatoys.ui.motion.ErrorCapsule
import com.hiynet.aspatoys.ui.motion.shake
import com.hiynet.aspatoys.ui.theme.ToysShape

/**
 * 可以改的一项文字设置：平时只显示当前值，点开才是输入框和「保存」。
 *
 * @param current 现在生效的内容，保存后由调用方更新。
 * @param check 返回不能保存的原因；能保存时返回 null。没过时输入框抖一下（demo-02）。
 */
@Composable
internal fun ToysGroupScope.ToysEditRow(
    title: String,
    current: String,
    onSave: (String) -> Unit,
    onReset: () -> Unit,
    value: String? = null,
    subtitle: String? = null,
    hint: String? = null,
    enabled: Boolean = true,
    check: (String) -> String? = { null },
) {
    val focus = LocalFocusManager.current
    var open by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable(current) { mutableStateOf(current) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorCount by remember { mutableIntStateOf(0) }

    fun save() {
        if (!enabled) return
        error = check(draft)
        if (error != null) {
            errorCount++
            return
        }
        focus.clearFocus()
        open = false
        onSave(draft)
    }

    ToysExpandableRow(title, open, { open = it }, subtitle = subtitle, value = value) {
        Column(
            Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it; error = null },
                    enabled = enabled,
                    singleLine = true,
                    isError = error != null,
                    shape = ToysShape.Small,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    modifier = Modifier.fillMaxWidth().shake(errorCount).semantics { contentDescription = title },
                )
                ErrorCapsule(error)
            }
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ToysPillButton("保存", ::save, enabled = enabled && draft.trim() != current)
                ToysPillButton("恢复默认", { error = null; focus.clearFocus(); open = false; onReset() }, enabled = enabled, tonal = false)
            }
        }
    }
}
