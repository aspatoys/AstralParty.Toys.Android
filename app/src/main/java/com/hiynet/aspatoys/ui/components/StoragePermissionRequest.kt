package com.hiynet.aspatoys.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.hiynet.aspatoys.data.settings.StorageAccess

@Composable
internal fun rememberStoragePermissionRequest(onLegacyResult: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        onLegacyResult()
    }
    return {
        if (StorageAccess.usesLegacyPermissions) {
            val missing = StorageAccess.missingLegacyPermissions(context)
            if (missing.isEmpty()) onLegacyResult() else request.launch(missing.toTypedArray())
        } else {
            StorageAccess.openAllFilesAccessSettings(context)
        }
    }
}
