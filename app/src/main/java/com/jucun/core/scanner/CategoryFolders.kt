package com.jucun.core.scanner

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jucun.core.model.FileInfo
import org.json.JSONArray

internal class CategoryFolders(context: Context) {
    private val prefs = context.getSharedPreferences("fixed_category_folders",0)
    fun read(): Map<CategoryKey,Uri> = prefs.all.mapNotNull { (key,value) ->
        runCatching {
            val label = JSONArray(key)
            (label.getString(0) to label.getString(1)) to Uri.parse(value as String)
        }.getOrNull()
    }.toMap()

    fun put(key: CategoryKey, folder: Uri?) {
        prefs.edit().putString(JSONArray(listOf(key.first,key.second)).toString(),folder?.toString()).commit()
    }
}

@Composable
internal fun CategoryFolderPanel(
    files: List<FileInfo>, labels: Set<CategoryKey>, enabled: Boolean,
    bindings: Map<CategoryKey,Uri>, unbind: (CategoryKey) -> Unit,
    preview: (Uri,CategoryKey) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var chosenMain by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    var chosenSub by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val selected = chosenMain?.let { it to chosenSub }
    val available = remember(files,labels) {
        files.filter { it.classificationStatus == "CLASSIFIED" }.flatMap {
            listOf(it.category to "",it.category to it.subCategory)
        }.filter { it in labels }.distinct()
    }
    TextButton(enabled = enabled, onClick = { expanded = true }) { Text("按分类设置固定目录") }
    if (expanded) {
        AlertDialog(onDismissRequest = { expanded = false }, title = { Text("选择要绑定的分类") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    item { Text("选择本次已分类的文件。二级分类单独绑定后，一级分类预览会跳过它。") }
                    items((available + bindings.keys).distinct()) { key ->
                        TextButton(enabled = key in available, onClick = { chosenMain = key.first; chosenSub = key.second; expanded = false }) {
                            Text(key.caption())
                        }
                        bindings[key]?.let {
                            Text(displayPath(it),style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { unbind(key) }) { Text("解除绑定") }
                        }
                    }
                    if (available.isEmpty()) item { Text("请先为文件选择分类。") }
                }
            }, confirmButton = { TextButton(onClick = { expanded = false }) { Text("关闭") } })
    }
    selected?.takeIf { it in available }?.let { key ->
        Text("固定目录 · ${key.caption()}")
        Text("选中目录就是最终位置。后续会自动沿用，确认后才会移动。",style = MaterialTheme.typography.bodySmall)
        val pick: (Uri) -> Unit = { preview(it,key) }
        val title = if (key in bindings) "更换目录并预览" else "绑定目录并预览"
        if (files.first().uri.startsWith("file:")) PhoneDirectoryPicker(title,enabled && phoneAccess(),pick)
        else FolderPickerButton(title,enabled,pick)
        TextButton(enabled = enabled, onClick = { chosenMain = null }) { Text("收起目录选择") }
    }
    bindings.forEach { (label,uri) ->
        if (label in available) OutlinedButton(enabled = enabled, onClick = { preview(uri,label) }) {
            Text("预览 · ${label.caption()} → ${displayPath(uri)}")
        }
    }
}
