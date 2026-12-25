package com.hiynet.aspatoys.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.window.DialogProperties
import com.hiynet.aspatoys.ui.theme.ToysFloating

/** 弹窗。和 Material 的 AlertDialog 一样，只是设了背景图时仍然不透明，不和下面的内容糊在一起。 */
@Composable
fun ToysAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    properties: DialogProperties = DialogProperties(),
) = ToysFloating {
    AlertDialog(onDismissRequest, confirmButton, modifier, dismissButton, title = title, text = text, properties = properties)
}

/** 底部面板，同样不透明。[containerColor] 不传就是面板色。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToysBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    containerColor: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit,
) = ToysFloating {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        containerColor = containerColor.takeOrElse { BottomSheetDefaults.ContainerColor },
        content = content,
    )
}
