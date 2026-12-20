package com.jucun.core.ui.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.jucun.core.database.*
import com.jucun.core.scanner.*
import java.text.DateFormat
import java.util.Date

@Composable
fun ScanHistory(dao: JucunDao, open: (String) -> Unit, back: () -> Unit) {
    val rows by produceState<List<ScanSummary>?>(null) { value = dao.history() }
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { SectionHeader("扫描历史",back) }
        if (rows == null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (rows?.isEmpty() == true) item { BlockTitle(Icons.Rounded.History,Accent.Sky,"还没有扫描记录","扫描后，可在这里继续整理。",Modifier.padding(16.dp)) }
        items(rows.orEmpty(),key = { it.session.scanId }) { row ->
            val task = row.session
            val action = when {
                task.unfinished -> "可继续"
                task.status == "PARTIAL" -> "部分跳过"
                task.status == "CANCELLED" -> "已取消"
                task.status == "MANUAL" -> "批量分类"
                else -> "查看结果"
            }
            Card(onClick = { open(task.scanId) },colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BlockTitle(if(task.unfinished) Icons.Rounded.PlayCircle else Icons.Rounded.FactCheck,
                        if(task.unfinished) Accent.Gold else Accent.Mint,action,
                        DateFormat.getDateTimeInstance(2,3).format(Date(task.startedAt)))
                    if (row.total>0) LinearProgressIndicator(progress={ (row.processed.toFloat()/row.total).coerceIn(0f,1f) },
                        modifier=Modifier.fillMaxWidth().padding(vertical=6.dp))
                    Text(runCatching { displayPath(android.net.Uri.parse(task.treeUri)) }.getOrDefault("已选文件"),maxLines = 2)
                    Text("已处理 ${row.processed}/${row.total}  ·  已分类 ${row.classified}",color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
