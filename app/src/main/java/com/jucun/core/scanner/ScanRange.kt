package com.jucun.core.scanner

import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun ScanRange(phone: Boolean, roots: List<Uri>, folder: Uri?, enabled: Boolean,
                       onSelect: (Uri?) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var error by remember { mutableStateOf("") }
    val all = if (phone) "手机里的所有文件" else "已添加的全部文件夹"
    val location = when {
        folder != null -> displayPath(folder).replaceFirst(Regex("^primary:|^/storage/emulated/0/"), "手机 / ")
        roots.isEmpty() -> "请选择文件夹"
        else -> all
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        AccentIcon(Icons.Rounded.Folder,Accent.Gold,40.dp)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text("扫描范围", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
            Text(location, style = MaterialTheme.typography.titleSmall)
        }
        val label = if (folder == null) "选文件夹" else "更换"
        if (phone) PhoneDirectoryAction(label, enabled, true, onSelect)
        else FolderPickerAction(label, enabled, true) {
            if (FolderPicker(context).handleResult(it,write = false) == null) error = "无法读取，请重新选择文件夹"
            else { error = ""; onSelect(it) }
        }
    }
    if (folder != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("含子文件夹", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant)
            TextButton(enabled = enabled, onClick = { error = ""; onSelect(null) }) {
                Text(if (phone) "扫描全机" else "扫描全部已添加目录")
            }
        }
    } else if (roots.isEmpty() && phone) Text("没有可读取的文件夹",color=colors.error)
    else if (!phone && roots.isNotEmpty()) Text("共 " + roots.size + " 个文件夹，含子文件夹",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
    if (error.isNotBlank()) Text(error, color = colors.error)
}
