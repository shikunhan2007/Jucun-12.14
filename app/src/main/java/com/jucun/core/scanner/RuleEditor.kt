package com.jucun.core.scanner

import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.classification.*
import org.json.JSONArray
import org.json.JSONObject

private fun store(context: Context) = context.getSharedPreferences("custom_rules", Context.MODE_PRIVATE)

internal fun readRules(context: Context): List<CustomRule> = runCatching {
    val prefs = store(context)
    val modern = prefs.contains("tree2")
    val data = JSONArray(prefs.getString(if (modern) "tree2" else "rules","[]"))
    val rows = List(data.length()) { i ->
        val row = data.getJSONObject(i)
        CustomRule(row.getString("name"),row.getString("terms"),row.optString("parent"),row.optString("origin"))
    }
    if (modern && StandardRules.valid(rows)) rows else StandardRules.migrate(rows)
}.getOrDefault(StandardRules.defaults)

@Composable
internal fun RuleEditor(rules: List<CustomRule>, enabled: Boolean, onAccessChange: () -> Unit, onChange: (List<CustomRule>) -> Unit) {
    val context = LocalContext.current
    val roots = rules.filter { it.parent.isEmpty() }
    var open by remember { mutableStateOf(false) }
    var branch by remember { mutableStateOf("") }
    var editing by remember { mutableIntStateOf(-2) }
    var parent by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var terms by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var permissions by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    fun edit(rule: CustomRule?, group: String = "") {
        parent = rule?.parent ?: group
        name = rule?.name.orEmpty()
        terms = rule?.terms.orEmpty()
        editing = if (rule == null) -1 else rules.indexOf(rule)
        deleting = false
        error = ""
    }
    fun save(next: List<CustomRule>) {
        if (!StandardRules.valid(next)) {
            error = "请至少保留一个一级分类，同一层级下名称不能重复"
            return
        }
        val data = JSONArray()
        next.forEach { data.put(JSONObject().put("name",it.name).put("terms",it.terms)
            .put("parent",it.parent).put("origin",it.origin)) }
        if (store(context).edit().putString("tree2",data.toString()).commit()) {
            editing = -2
            branch = parent.ifEmpty { if (deleting) "" else name.trim() }
            onChange(next)
        } else error = "未能保存，请检查存储空间"
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text("我的分类 · ${roots.size} 个一级 / ${rules.size - roots.size} 个二级",style = MaterialTheme.typography.titleMedium)
            Text(roots.joinToString(" · ") { it.name },maxLines = 2,style = MaterialTheme.typography.bodyMedium)
            TextButton(enabled = enabled,onClick = { open = !open }) { Text(if (open) "收起分类" else "管理分类与关键词") }
            if (open) {
                roots.forEach { root ->
                    val children = rules.filter { it.parent == root.name }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth()) {
                        TextButton(modifier = Modifier.weight(1f), enabled = enabled,onClick = {
                            branch = if (branch == root.name) "" else root.name
                        }) { Text((if (branch == root.name) "▾ " else "▸ ") + root.name + "（${children.size}）") }
                        TextButton(enabled = enabled,onClick = { edit(root) }) { Text("编辑") }
                    }
                    if (branch == root.name) Column(Modifier.padding(start = 14.dp)) {
                        children.forEach { sub ->
                            TextButton(enabled = enabled,onClick = { edit(sub) }) {
                                Text(sub.name,Modifier.weight(1f))
                                Text("编辑")
                            }
                        }
                        TextButton(enabled = enabled,onClick = { edit(null,root.name) }) { Text("＋ 添加二级分类") }
                    }
                }
                TextButton(enabled = enabled,onClick = { edit(null) }) { Text("＋ 添加一级分类") }
                if (!rememberPhoneAccess()) TextButton(enabled = enabled,onClick = { permissions = true }) { Text("管理目录授权") }
            }
        }
    }
    if (editing >= -1) AlertDialog(onDismissRequest = { editing = -2 },
        title = { Text(if (deleting) "确认移除分类？" else if (parent.isEmpty()) "一级分类" else "$parent · 二级分类") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            if (!deleting) {
                OutlinedTextField(name,{ name = it },singleLine = true,label = { Text("分类名称") })
                OutlinedTextField(terms,{ terms = it },maxLines = 6,label = { Text("关键词，用逗号分隔") })
                if (editing >= 0) TextButton(onClick = { deleting = true; error = "" }) { Text("移除分类") }
            } else {
                Text("移除「${rules[editing].name}」" + if (parent.isEmpty()) "及其全部二级分类？" else "？")
            }
            Text("修改会清空扫描预览，不会移动、改名或删除文件。")
            if (error.isNotEmpty()) Text(error,color = MaterialTheme.colorScheme.error)
        } },
        confirmButton = { TextButton(onClick = {
            val r = CustomRule(name.trim(),terms.trim(),parent,rules.getOrNull(editing)?.origin.orEmpty())
            if (!deleting && !r.valid()) error = "请输入有效分类名（1–48 字），关键词不超过 1024 字"
            else save(StandardRules.update(rules,editing,if (deleting) null else r))
        }) { Text(if (deleting) "确认移除" else "保存") } },
        dismissButton = { TextButton(onClick = { editing = -2 }) { Text("取消") } })
    if (permissions) AlertDialog(onDismissRequest = { permissions = false },title = { Text("矩存的目录授权") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("撤销长期授权不会删除文件。下次访问或撤销移动时需重新授权。")
            val resolver = context.contentResolver
            val grants = remember(refresh) { resolver.persistedUriPermissions.filter { DocumentsContract.isTreeUri(it.uri) } }
            if (grants.isEmpty()) Text("暂无长期目录授权")
            grants.forEach { grant ->
                Text(DocumentsContract.getTreeDocumentId(grant.uri))
                TextButton(onClick = {
                    try {
                        resolver.releasePersistableUriPermission(grant.uri,
                            (if (grant.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                            (if (grant.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0))
                        refresh++
                        onAccessChange()
                    } catch (_: SecurityException) { refresh++ }
                }) { Text(if (grant.isWritePermission) "撤销读写授权" else "撤销读取授权") }
            }
        } },confirmButton = { TextButton(onClick = { permissions = false }) { Text("关闭") } })
}
