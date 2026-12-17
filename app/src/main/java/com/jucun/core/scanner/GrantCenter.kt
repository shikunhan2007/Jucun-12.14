package com.jucun.core.scanner

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Composable
internal fun GrantCenter(back: ()->Unit) {
    val ctx = LocalContext.current
    val phone = rememberPhoneAccess()
    var version by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var revoke by remember { mutableStateOf<Uri?>(null) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { version++ }
    val grants = remember(version) { ctx.contentResolver.persistedUriPermissions.filter {
        android.provider.DocumentsContract.isTreeUri(it.uri)
    } }
    val fixed = remember(version) { CategoryFolders(ctx).read() }
    fun add(uri: Uri,write: Boolean) {
        message = if (FolderPicker(ctx).handleResult(uri,write) != null) "已保存目录权限" else "授权未成功，请检查系统限制"
        version++
    }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(18.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            TextButton(onClick = back) { Text("返回") }
            Text("目录权限",style = MaterialTheme.typography.headlineMedium)
        }
        item {
            Card(Modifier.fillMaxWidth(),colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(18.dp)) {
                    Text(if (phone) "全机访问已开启" else "指定目录模式",style = MaterialTheme.typography.titleMedium)
                    AccessSettings(phone)
                    if (phone) Text("撤销单个目录的授权不会关闭系统全机访问。如需限制范围，请先关闭全机访问。",style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            Text("系统文件选择器",style = MaterialTheme.typography.titleMedium)
            Text("源目录可先只读。移动时源和目标都需要读写权限。已授权目录可在文件页浏览。",style = MaterialTheme.typography.bodySmall)
            FolderPickerButton("添加源目录 · 读取") { add(it,false) }
            FolderPickerButton("授权源目录或目标目录 · 读写") { add(it,true) }
            if (message.isNotBlank()) Text(message,color = MaterialTheme.colorScheme.primary)
        }
        item { Text("已授权目录 · ${grants.size}",style = MaterialTheme.typography.titleMedium) }
        items(grants,key = { it.uri.toString() }) { g ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    val available by produceState<Boolean?>(null,g.uri,version) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            runCatching { docRoot(ctx,g.uri)?.canRead() == true }.getOrDefault(false)
                        }
                    }
                    Text(displayPath(g.uri))
                    if (available == false) Text("目录已失效或设备离线",color = MaterialTheme.colorScheme.error)
                    Text(if (g.isWritePermission && g.isReadPermission) "读写" else if (g.isReadPermission) "只读" else "仅写入",
                        color = MaterialTheme.colorScheme.primary)
                    Row {
                        FolderPickerAction("重新授权",true,true) {
                            if (it == g.uri) add(it,true) else message = "请选回原目录"
                        }
                        TextButton(onClick = { revoke = g.uri }) { Text("撤销权限") }
                    }
                }
            }
        }
        if (fixed.isNotEmpty()) item { Text("分类固定目录",style = MaterialTheme.typography.titleMedium) }
        items(fixed.entries.toList()) { (label,uri) ->
            Text(label.caption()+" · "+displayPath(uri))
            if (!writable(ctx,uri)) Text("需要重新授权",color = MaterialTheme.colorScheme.error)
        }
    }
    revoke?.let { uri ->
        AlertDialog(onDismissRequest = { revoke = null },title = { Text("撤销目录权限？") },
            text = { Text("${displayPath(uri)} 的文件会保留。以后整理或恢复时可能需要重新授权。") },
            confirmButton = { TextButton(onClick = {
                try {
                    val g = grants.first { it.uri == uri }
                    ctx.contentResolver.releasePersistableUriPermission(uri,
                        (if (g.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                        (if (g.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0))
                    message = "已撤销目录授权"
                } catch (e: Exception) { message = friendly(e) }
                version++
                revoke = null
            }) { Text("撤销") } },dismissButton = { TextButton(onClick = { revoke = null }) { Text("取消") } })
    }
}
