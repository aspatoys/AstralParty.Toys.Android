package com.hiynet.aspatoys.ui.components

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** 有未保存的更改时返回：保存 / 不保存；点外面或再按返回就是继续编辑。 */
@Composable
fun UnsavedChangesDialog(onSave: () -> Unit, onDiscard: () -> Unit, onKeepEditing: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("保存刚才的更改？") },
        text = { Text("不保存的话，这次改动会丢掉。") },
        confirmButton = { Button(onClick = onSave) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDiscard) { Text("不保存") } },
    )
}
