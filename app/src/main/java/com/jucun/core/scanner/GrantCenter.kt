package com.jucun.core.scanner

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import com.jucun.core.ui.theme.*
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
    val readPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { u -> add(u,false) } }
    val writePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let { u -> add(u,true) } }
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    Column(Modifier.fillMaxSize()) {
        SectionHeader("目录权限",back)
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp,6.dp,16.dp,24.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(heroBrush(),MaterialTheme.shapes.large).padding(18.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        AccentIcon(Icons.Rounded.Shield,Accent.Blue,42.dp,true)
                        Column {
                            Text("当前访问范围",style=t.labelMedium,color=c.onSurfaceVariant)
                            Text(if(phone) "全部可访问文件" else "仅指定文件夹",style=t.titleMedium,fontWeight=FontWeight.Bold)
                        }
                    }
                    AccessSettings(phone)
                    if(phone) Text("单独撤销下方权限后，全机访问仍然有效。",style=t.bodySmall,color=c.onSurfaceVariant)
                }
            }
            item {
                Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                    Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Text("添加文件夹",style=t.titleMedium,fontWeight=FontWeight.Bold)
                        Text("浏览和分类只需读取。要移动文件，原文件夹和目标文件夹都需允许读写。",style=t.bodySmall,color=c.onSurfaceVariant)
                        Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(modifier=Modifier.weight(1f),onClick={readPicker.launch(null)}) {
                                Icon(Icons.Rounded.Visibility,null,Modifier.size(18.dp)); Text(" 只读")
                            }
                            Button(modifier=Modifier.weight(1f),onClick={writePicker.launch(null)}) {
                                Icon(Icons.AutoMirrored.Rounded.DriveFileMove,null,Modifier.size(18.dp)); Text(" 读写")
                            }
                        }
                        if(message.isNotBlank()) Text(message,style=t.bodyMedium,color=c.primary)
                    }
                }
            }
            item { Text("已授权目录  ${grants.size}",style=t.titleMedium,fontWeight=FontWeight.Bold) }
            if(grants.isEmpty()) item {
                Text("还没有单独授权的文件夹",style=t.bodyMedium,color=c.onSurfaceVariant)
            }
            items(grants,key={ it.uri.toString() }) { g ->
                val available by produceState<Boolean?>(null,g.uri,version) {
                    value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching { docRoot(ctx,g.uri)?.canRead()==true }.getOrDefault(false)
                    }
                }
                val path=displayPath(g.uri)
                val access=if(g.isWritePermission && g.isReadPermission) "读写" else if(g.isReadPermission) "只读" else "仅写入"
                Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                    Column(Modifier.fillMaxWidth().padding(start=16.dp,end=14.dp,top=16.dp,bottom=4.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                            AccentIcon(Icons.Rounded.Folder,Accent.Gold)
                            Column(Modifier.weight(1f)) {
                                Text(path.trimEnd('/').substringAfterLast('/').substringAfterLast(':').ifBlank { "存储根目录" },
                                    style=t.titleSmall,fontWeight=FontWeight.Bold)
                                Text(path,style=t.bodySmall,color=c.onSurfaceVariant)
                            }
                            Surface(shape=MaterialTheme.shapes.small,color=c.primary.copy(.09f)) {
                                Text(access,Modifier.padding(9.dp,4.dp),color=c.primary,style=t.labelMedium)
                            }
                        }
                        if(available==false) Text("目录已失效或设备离线",color=c.error,style=t.bodySmall)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                            FolderPickerAction("重新授权",true,true) {
                                if(it==g.uri) add(it,true) else message="请选回原目录"
                            }
                            TextButton(onClick={ revoke=g.uri }) { Text("撤销权限",color=c.error) }
                        }
                    }
                }
            }
            if(fixed.isNotEmpty()) item { Text("分类固定目录",style=t.titleMedium,fontWeight=FontWeight.Bold) }
            items(fixed.entries.toList()) { (label,uri) ->
                val active by produceState<Boolean?>(null,uri,version) {
                    value=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { writable(ctx,uri) }.getOrDefault(false) }
                }
                Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        Text(label.caption(),style=t.titleSmall)
                        Text(displayPath(uri),style=t.bodySmall,color=c.onSurfaceVariant)
                        if(active==false) Text("需要重新授权",color=c.error,style=t.bodySmall)
                    }
                }
            }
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
