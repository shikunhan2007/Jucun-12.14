package com.jucun.core.scanner

import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.dp
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun FolderPickerButton(
    label: String = "选择文件夹",
    enabled: Boolean = true,
    onFolderSelected: (Uri) -> Unit
) {
    FolderPickerAction(label,enabled,false,onFolderSelected)
}

@Composable
internal fun FolderPickerAction(label: String, enabled: Boolean, compact: Boolean, onFolderSelected: (Uri) -> Unit) {
    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onFolderSelected(uri)
        }
    }

    if (compact) {
        TextButton(enabled = enabled,onClick = { folderPickerLauncher.launch(null) }) { Text(label) }
    } else Button(
        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
        enabled = enabled,
        onClick = {
            folderPickerLauncher.launch(null)
        }
    ) {
        Text(label)
    }
}
