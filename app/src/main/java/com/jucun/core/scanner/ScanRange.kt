package com.jucun.core.scanner

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun ScanRange(phone: Boolean, roots: List<Uri>, folder: Uri?, enabled: Boolean,
                       onSelect: (Uri?) -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf("") }
    Text("扫描范围", style = MaterialTheme.typography.titleMedium)
    Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = folder == null, enabled = enabled, onClick = {
            if (folder != null) onSelect(null)
        }, label = { Text(if (phone) "全部文件" else "全部已添加目录") })
        Box(Modifier.weight(1f)) {
            val label = if (folder == null) "选择文件夹" else "更换文件夹"
            if (phone) PhoneDirectoryPicker(label,enabled,onSelect)
            else FolderPickerButton(label,enabled) {
                if (FolderPicker(context).handleResult(it,write = false) == null) error = "未取得目录读取权限"
                else { error = ""; onSelect(it) }
            }
        }
    }
    Text(when {
        folder != null -> displayPath(folder) + " · 包含子文件夹"
        roots.isEmpty() -> if (phone) "未找到可读取的存储卷，请检查设备。" else "选择一个文件夹，或开启共享存储访问。"
        phone -> "覆盖 ${roots.size} 个共享存储卷，跳过回收站和系统受限目录。"
        else -> "已添加 ${roots.size} 个目录，包含子文件夹。"
    }, style = MaterialTheme.typography.bodySmall)
    if (!phone) AccessSettings(false,enabled)
    if (error.isNotBlank()) Text(error,color = MaterialTheme.colorScheme.error)
}
