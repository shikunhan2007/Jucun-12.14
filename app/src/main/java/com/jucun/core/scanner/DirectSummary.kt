package com.jucun.core.scanner

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.core.ui.theme.*

@Composable
internal fun DirectSummary(plan:DirectPlan?,chosen:Set<String>,enabled:Boolean,
    select:(Set<String>)->Unit,adjust:()->Unit,rename:()->Unit) {
    val c=MaterialTheme.colorScheme
    val t=MaterialTheme.typography
    var all by remember(plan) { mutableStateOf(false) }
    Surface(shape=MaterialTheme.shapes.large,color=c.surface,modifier=Modifier.fillMaxWidth().padding(top=10.dp)) {
        Column(Modifier.padding(horizontal=14.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                BlockTitle(Icons.Rounded.FolderCopy,Accent.Gold,"文件去向",modifier=Modifier.weight(1f))
                TextButton(onClick=adjust,enabled=enabled) { Text("调整去向") }
            }
            if(plan==null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("正在核对文件夹…")
                return@Column
            }
            if(plan.blocked>0) Text("${plan.blocked} 份暂时不能移动，原因见文件下方。",color=c.error)
            if(plan.settled>0) Text("${plan.settled} 份已在对应文件夹，无需移动。",color=c.onSurfaceVariant)
            val groups=remember(plan) { plan.groups.entries.toList() }
            if(groups.isEmpty()) return@Column
            TextButton(onClick={all=!all},modifier=Modifier.fillMaxWidth()) {
                Text(if(all) "收起文件夹" else "查看全部去向（" + groups.size + " 个文件夹）")
                Icon(if(all) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,null)
            }
            if (all) {
            for ((dir,files) in groups) {
                val keys=remember(files) { files.map { it.file.uri }.toSet() }
                val n=keys.count { it in chosen }
                val status=when {
                    n==0 -> "留在原处"
                    dir.missing.isNotEmpty() -> "新建"
                    dir.route.bound!=null -> "固定目录"
                    else -> "已有"
                }
                HorizontalDivider(color=c.outlineVariant.copy(.45f))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(n==keys.size,{select(if(it) chosen+keys else chosen-keys)},enabled=enabled)
                    Column(Modifier.weight(1f).padding(vertical=6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("$status · $n / ${keys.size} 份",style=t.labelLarge,color=if(n>0)c.primary else c.onSurfaceVariant)
                        Text(readablePlace(dir.path),style=t.bodyLarge,fontWeight=FontWeight.SemiBold)
                        if(n>0 && dir.missing.size>1) Text("将新建 "+dir.missing.joinToString(" → "),style=t.bodySmall)
                    }
                }
            }
            }
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={select(if(chosen==plan.ready) emptySet() else plan.ready)},enabled=enabled) {
                    Text(if(chosen==plan.ready)"取消全选" else "全选")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick=rename,enabled=enabled && chosen.isNotEmpty()) { Text("改名与重名处理") }
            }
        }
    }
}