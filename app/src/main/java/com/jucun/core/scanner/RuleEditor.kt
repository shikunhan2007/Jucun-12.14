package com.jucun.core.scanner

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import com.jucun.core.ui.theme.Accent
import com.jucun.core.ui.theme.AccentIcon
import kotlinx.coroutines.*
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
        CustomRule(row.getString("name"),row.getString("terms"),row.optString("parent"),row.optString("origin"),
            if (row.has("purpose")) row.getString("purpose") else null,
            if (row.has("examples")) row.getString("examples") else null)
    }
    val rules = if (modern && StandardRules.valid(rows)) rows else StandardRules.migrate(rows)
    StandardRules.sharedRules(rules)
}.getOrElse { StandardRules.defaults }

private fun saveRules(context: Context, rules: List<CustomRule>): Boolean {
    val data = JSONArray()
    rules.forEach { data.put(JSONObject().put("name",it.name).put("terms",it.terms)
        .put("parent",it.parent).put("origin",it.origin).put("purpose",it.purpose).put("examples",it.examples)) }
    return store(context).edit().putString("tree2",data.toString()).commit()
}

@Composable
internal fun SectionHeader(title: String, back: () -> Unit, enabled: Boolean = true,
                           end: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick=back,enabled=enabled) { Icon(Icons.AutoMirrored.Rounded.ArrowBack,"返回") }
        Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        end()
    }
}

@Composable
internal fun RuleLink(rules: List<CustomRule>, enabled: Boolean, open: ()->Unit) {
    val count = rules.count { it.parent.isEmpty() }
    Surface(onClick=open, enabled=enabled, shape=MaterialTheme.shapes.large, color=MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            AccentIcon(Icons.Rounded.Category,Accent.Violet)
            Column(Modifier.weight(1f)) {
                Text("分类管理",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                Text("$count 个一级分类 · ${rules.size-count} 个二级分类",style=MaterialTheme.typography.bodySmall,
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight,null)
        }
    }
}

@Composable
internal fun RuleManager(back: () -> Unit) {
    val context=LocalContext.current
    var rules by remember { mutableStateOf(readRules(context)) }
    val roots=rules.filter { it.parent.isEmpty() }
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    var branch by rememberSaveable { mutableStateOf("") }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var parent by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    fun edit(rule: CustomRule?, group:String="") {
        error=""
        parent=rule?.parent ?: group
        selected=rule?.label.orEmpty()
    }
    val active=selected
    BackHandler { if (!saving) { if (active!=null) selected=null else back() } }
    if (active != null) {
        val index=rules.indexOfFirst { it.label==active }
        val old=rules.getOrNull(index)
        val title=(if(old==null) "添加" else "编辑") + (if(parent.isEmpty()) "一级分类" else "二级分类")
        var name by rememberSaveable(active) { mutableStateOf(old?.name.orEmpty()) }
        var terms by rememberSaveable(active) { mutableStateOf(old?.terms.orEmpty()) }
        var purpose by rememberSaveable(active) { mutableStateOf(old?.usage.orEmpty()) }
        var examples by rememberSaveable(active) { mutableStateOf(old?.titles.orEmpty()) }
        fun commit(remove: Boolean) {
            if (saving) return
            val proposed=CustomRule(name.trim(),terms.trim(),parent,old?.origin.orEmpty(),
                purpose.trim().takeUnless { it==old?.usage.orEmpty() } ?: old?.purpose,
                examples.trim().takeUnless { it==old?.titles.orEmpty() } ?: old?.examples)
            if (!remove && !proposed.valid()) {
                error="分类名需 1–48 字，不能包含路径符号或使用保留名称。"
                return
            }
            val next=StandardRules.update(rules,index,if(remove) null else proposed)
            if (!StandardRules.valid(next)) {
                error="同一层级不能重名，请至少保留一个一级分类。"
                return
            }
            saving=true
            scope.launch {
                val ok=withContext(Dispatchers.IO) { runCatching { saveRules(context,next) }.getOrDefault(false) }
                saving=false
                if(ok) {
                    rules=next
                    branch=parent.ifBlank { if (remove) "" else proposed.name }
                    expanded=parent.isNotEmpty()
                    selected=null
                } else error="保存失败，请检查剩余空间后再试。"
            }
        }
        var extra by rememberSaveable(active) { mutableStateOf("") }
        Column(Modifier.fillMaxSize().imePadding()) {
            SectionHeader(title,{ selected=null },!saving) {
                if(old!=null) IconButton(enabled=!saving,onClick={ deleting=true }) {
                    Icon(Icons.Rounded.DeleteOutline,"移除分类",tint=c.error)
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=16.dp),
                verticalArrangement=Arrangement.spacedBy(14.dp)) {
                if(parent.isNotBlank()) Surface(shape=MaterialTheme.shapes.medium,color=c.primaryContainer.copy(alpha=.48f)) {
                    Text("所属一级分类    $parent",Modifier.fillMaxWidth().padding(14.dp),style=t.titleSmall)
                }
                Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                    Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                        OutlinedTextField(name,{ if(it.length<=48) name=it },Modifier.fillMaxWidth(),enabled=!saving,
                            label={ Text("分类名称") },singleLine=true)
                        OutlinedTextField(terms,{ if(it.length<=1024) terms=it },Modifier.fillMaxWidth(),enabled=!saving,
                            label={ Text("识别关键词") },placeholder={ Text("多个关键词用逗号隔开") },maxLines=5)
                        OutlinedTextField(purpose,{ if(it.length<=512) purpose=it },Modifier.fillMaxWidth(),enabled=!saving,
                            label={ Text("用途描述") },placeholder={ Text("这类文件通常用来做什么？") },minLines=2,maxLines=5)
                        OutlinedTextField(examples,{ if(it.length<=1024) examples=it },Modifier.fillMaxWidth(),enabled=!saving,
                            label={ Text("示例标题") },placeholder={ Text("每行一个文件标题") },minLines=3,maxLines=6)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            OutlinedTextField(extra,{ if(it.length<=100) extra=it },Modifier.weight(1f),singleLine=true,
                                enabled=!saving,placeholder={ Text("新示例") })
                            TextButton(enabled=!saving && extra.isNotBlank() && extra.length+examples.length<1024,
                                onClick={ examples=(examples.trimEnd()+"\n"+extra.trim()).trim(); extra="" }) { Text("添加示例") }
                        }
                    }
                }
                Text("新规则在下次扫描时生效，不会移动或删除已有文件。",style=t.bodySmall,color=c.onSurfaceVariant)
                Spacer(Modifier.height(4.dp))
            }
            if(error.isNotEmpty()) Text(error,Modifier.padding(horizontal=18.dp),color=c.error)
            Button(enabled=!saving,onClick={
                if(extra.isNotBlank()) {
                    if(extra.length+examples.length>=1024) { error="示例标题最多 1024 字"; return@Button }
                    examples=(examples.trimEnd()+"\n"+extra.trim()).trim()
                    extra=""
                }
                commit(false)
            },modifier=Modifier.fillMaxWidth().padding(16.dp).heightIn(min=48.dp)) { Text(if(saving) "正在保存…" else "保存") }
        }
        if(deleting && old!=null) AlertDialog(onDismissRequest={deleting=false},
            title={Text("移除分类？")},text={Text("将移除「${old.name}」"+(if(parent.isBlank()) "及其全部二级分类" else "")+"，原文件不变。")},
            confirmButton={TextButton(onClick={deleting=false;commit(true)}){Text("确认移除",color=c.error)}},
            dismissButton={TextButton(onClick={deleting=false}){Text("取消")}})
        return
    }
    Column(Modifier.fillMaxSize()) {
        SectionHeader("分类管理",back)
        LazyColumn(contentPadding=PaddingValues(16.dp,6.dp,16.dp,28.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                Text("${roots.size} 个一级分类 · ${rules.size-roots.size} 个二级分类",style=t.bodyMedium,color=c.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                FilledTonalButton(onClick={edit(null)}) {
                    Icon(Icons.Rounded.Add,null); Text(" 添加一级分类")
                }
            }
            items(roots,key={it.name}) { root ->
                val children=rules.filter { it.parent==root.name }
                val open=branch==root.name
                Surface(shape=MaterialTheme.shapes.large,color=c.surface) {
                    Column {
                        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.fillMaxWidth().clickable {
                            branch=if(open) "" else root.name; expanded=false
                        }.padding(start=14.dp,end=4.dp,top=6.dp,bottom=6.dp)) {
                            Icon(if(open) Icons.Rounded.ExpandMore else Icons.Rounded.ChevronRight,null,tint=c.primary)
                            Text(root.name,Modifier.padding(horizontal=8.dp).weight(1f),style=t.titleMedium,fontWeight=FontWeight.Bold)
                            Text("${children.size} 个子分类",style=t.bodySmall,color=c.onSurfaceVariant)
                            IconButton(onClick={edit(root)}) { Icon(Icons.Rounded.Edit,"编辑${root.name}",Modifier.size(19.dp)) }
                        }
                        if(open) Surface(Modifier.padding(start=10.dp,end=10.dp,bottom=10.dp),
                            shape=MaterialTheme.shapes.medium,color=c.primary.copy(alpha=.055f)) {
                            Column(Modifier.fillMaxWidth()) {
                                TextButton(onClick={ edit(null,root.name) }) { Icon(Icons.Rounded.Add,null);Text(" 添加二级分类") }
                                (if(expanded) children else children.take(3)).forEach { child ->
                                    HorizontalDivider(Modifier.padding(horizontal=14.dp),color=c.outlineVariant.copy(alpha=.45f))
                                    Row(Modifier.fillMaxWidth().clickable { edit(child) }.padding(14.dp),
                                        verticalAlignment=Alignment.CenterVertically) {
                                        Text(child.name,Modifier.weight(1f),style=t.bodyLarge)
                                        Icon(Icons.Rounded.ChevronRight,"编辑${child.name}",tint=c.onSurfaceVariant)
                                    }
                                }
                                if(children.size>3) TextButton(onClick={expanded=!expanded}) {
                                    Text(if(expanded) "收起" else "查看其余 ${children.size-3} 项")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
