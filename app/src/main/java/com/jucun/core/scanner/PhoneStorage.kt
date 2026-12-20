package com.jucun.core.scanner

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import java.io.File
import kotlinx.coroutines.*

internal fun phoneAccess() = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

internal fun volumes(ctx: Context): List<File> {
    if (Build.VERSION.SDK_INT < 30 || !phoneAccess()) return emptyList()
    return ctx.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { it.directory }
        .filter { it.isDirectory && it.canRead() }.distinctBy { it.absolutePath }
}

internal fun filePath(u: Uri) = File(requireNotNull(u.path))
internal fun Uri.isGalleryItem() = scheme == "content" && !DocumentsContract.isTreeUri(this)

internal fun displayPath(u: Uri): String = when {
    u.isGalleryItem() -> "图库所选图片"
    u.scheme == "file" -> filePath(u).absolutePath
    u.pathSegments.size == 2 -> DocumentsContract.getTreeDocumentId(u)
    else -> DocumentsContract.getDocumentId(u)
}
internal fun docRoot(ctx: Context,u: Uri) = if (u.scheme == "file")
    DocumentFile.fromFile(checkedFile(ctx,u)) else DocumentFile.fromTreeUri(ctx,u)

internal fun accessible(base: File, child: File): Boolean {
    val relative = child.absoluteFile.relativeToOrNull(base.absoluteFile)?.invariantSeparatorsPath ?: return false
    if (relative.split('/').any { it == ".." || it == "." }) return false
    return listOf("Android/data","Android/obb","Android/sandbox").none {
        relative.equals(it,true) || relative.startsWith("$it/",true)
    }
}

internal fun checkedFile(ctx: Context,u: Uri): File {
    check(phoneAccess()) { "系统访问权限已关闭" }
    val f = filePath(u)
    check(f.absolutePath == f.canonicalPath && volumes(ctx).any { accessible(it,f) }) { "路径不在可访问的共享存储中" }
    return f
}

@Composable
internal fun rememberPhoneAccess(): Boolean {
    var active by remember { mutableStateOf(phoneAccess()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { active = phoneAccess() }
    return active
}

@Composable
internal fun AccessSettings(active: Boolean, enabled: Boolean = true) {
    if (Build.VERSION.SDK_INT < 30) return
    val ctx = LocalContext.current
    var error by remember { mutableStateOf("") }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {}
    Text(if (active) "已开启共享存储访问。浏览和分类不改动文件，移动前需单独确认。"
        else "全机浏览需要一次系统设置。该权限允许读写共享存储，可随时关闭。也可只使用已添加目录。",
        style = MaterialTheme.typography.bodySmall)
    TextButton(enabled = enabled,onClick = {
        try {
            launcher.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,Uri.parse("package:${ctx.packageName}")))
        } catch (_: Exception) {
            try { launcher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            catch (_: Exception) { error = "请在系统设置中找到矩存的所有文件访问权限" }
        }
    }) { Text(if (active) "管理系统访问权限" else "开启所有文件访问权限") }
    if (error.isNotBlank()) Text(error)
}

@Composable
internal fun PhoneDirectoryPicker(label: String, enabled: Boolean, onPick: (Uri) -> Unit) {
    PhoneDirectoryAction(label, enabled, false, onPick)
}

@Composable
internal fun PhoneDirectoryAction(label: String, enabled: Boolean, compact: Boolean, onPick: (Uri) -> Unit) {
    val ctx = LocalContext.current
    var opened by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf<File?>(null) }
    var children by remember { mutableStateOf(emptyList<File>()) }
    var problem by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf(false) }
    val open = { current = null; opened = true }
    if (compact) TextButton(enabled = enabled, onClick = open) { Text(label) }
    else Button(modifier=Modifier.fillMaxWidth().heightIn(min=50.dp),enabled = enabled, onClick = open) { Text(label) }
    if (!opened) return
    LaunchedEffect(current) {
        ready = false
        children = emptyList()
        problem = ""
        val here = current
        try {
            children = withContext(Dispatchers.IO) {
                val roots = volumes(ctx)
                if (here == null) roots else {
                    checkedFile(ctx,Uri.fromFile(here))
                    checkNotNull(here.listFiles()) { "无法读取此目录" }.filter {
                        it.isDirectory && it.name != BIN && it.canRead() && it.canonicalPath == it.absolutePath &&
                            roots.any { base -> accessible(base,it) }
                    }.sortedBy { it.name.lowercase() }
                }
            }
            ready = true
        } catch (e: Exception) { problem = friendly(e) }
    }
    AlertDialog(onDismissRequest = { opened = false },title = { Text(label) },
        text = { Column {
            Text(current?.path ?: "共享存储",style = MaterialTheme.typography.bodySmall)
            if (current != null) TextButton(onClick = {
                current = if (volumes(ctx).any { it == current }) null else current?.parentFile
            }) { Text("上一级") }
            if (problem.isNotEmpty()) Text(problem)
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(children) { child ->
                    TextButton(onClick = { current = child },enabled = ready) {
                        Text(if (current == null) child.path else child.name,Modifier.fillMaxWidth())
                    }
                }
            }
        } },confirmButton = { TextButton(enabled = current != null && ready,onClick = {
            opened = false
            current?.let { onPick(Uri.fromFile(it)) }
        }) { Text("选择此目录") } },
        dismissButton = { TextButton(onClick = { opened = false }) { Text("取消") } })
}
