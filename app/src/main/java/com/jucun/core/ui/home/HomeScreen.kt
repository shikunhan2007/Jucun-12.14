package com.jucun.core.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDao
import com.jucun.core.scanner.unfinished
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun ActionRow(icon: ImageVector, title: String, detail: String, action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = action, shape = RoundedCornerShape(20.dp), color = c.surface) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(15.dp), color = c.primary.copy(alpha = .11f)) {
                Icon(icon, null, Modifier.padding(12.dp), tint = c.primary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(detail, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ChevronRight, null, tint = c.outline)
        }
    }
}

@Composable
private fun FolderArt(modifier: Modifier) {
    Canvas(modifier) {
        val u = size.width / 120f
        fun pt(x: Int, y: Int) = Offset(x*u, y*u)
        fun rect(color: Color, x: Int, y: Int, w: Int, h: Int, r: Int) =
            drawRoundRect(color, pt(x,y), Size(w*u,h*u), CornerRadius(r*u))
        drawCircle(Color.White.copy(.09f), 57*u)
        rotate(-10f) {
            rect(Color(0xFF92C9FF), 13,31,46,26,8)
            rect(Color(0xFF92C9FF), 13,39,94,60,9)
            rotate(15f) { rect(Color(0xFFD6EDFF), 31,25,69,59,6) }
            rect(Color.White, 26,31,70,50,6)
            rect(Color(0xFF96B4DB), 34,39,38,4,2)
            rect(Color(0xFF96B4DB), 34,47,52,3,1)
            rect(Color(0xFF67E2D5), 13,56,95,44,9)
            rect(Color.White.copy(.7f), 23,66,26,5,2)
        }
        drawCircle(Color(0xFF163C72), 17*u, pt(93,88))
        drawLine(Color.White, pt(86,88), pt(91,93), 3*u, StrokeCap.Round)
        drawLine(Color.White, pt(91,93), pt(101,82), 3*u, StrokeCap.Round)
    }
}

private data class Summary(val id: String, val unfinished: Boolean, val processed: Int, val date: String, val total: Int, val classified: Int)

@Composable
fun HomeScreen(
    dao: JucunDao,
    openScan: (String) -> Unit,
    scans: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenDuplicate: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val summary by produceState<Summary?>(null, dao) {
        val row = dao.history().firstOrNull() ?: return@produceState
        value = Summary(row.session.scanId,row.session.unfinished,row.processed,
            SimpleDateFormat("MM 月 dd 日  HH:mm", Locale.CHINA).format(Date(row.session.startedAt)),
            row.total, row.classified)
    }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.FolderSpecial, null, Modifier.size(36.dp), tint = c.primary)
                Text("矩存", Modifier.padding(start = 8.dp).weight(1f), style = t.headlineSmall, fontWeight = FontWeight.Bold)
                FilledTonalIconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Tune, "个性化设置") }
            }
        }
        item {
            val base = if (c.background.luminance() < .5f) c.primaryContainer else c.primary
            val deep = lerp(base, Color(0xFF0B2047), .36f)
            Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(deep, base)), RoundedCornerShape(26.dp)).padding(22.dp)) {
                FolderArt(Modifier.align(Alignment.CenterEnd).fillMaxWidth(.36f).aspectRatio(1f))
                Column(Modifier.fillMaxWidth(.64f)) {
                    Text("智能分类", color = Color.White, style = t.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(7.dp))
                    Text("按预设或自定义分类整理文件", color = Color.White, style = t.bodyMedium)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = onOpenScanner, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = deep),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                        Icon(Icons.Rounded.CenterFocusStrong, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("进入分类")
                    }
                }
            }
        }
        item {
            val info = summary
            Surface(onClick = { if (info == null) scans() else openScan(info.id) },shape = RoundedCornerShape(20.dp), color = c.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text(if (info?.unfinished == true) "最近扫描 · 继续任务 ›" else "最近扫描 · 查看结果 ›", style = t.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (info == null) {
                        Text("首次扫描后，这里会显示文件数量和分类进度。", style = t.bodyMedium, color = c.onSurfaceVariant)
                    } else {
                        Text(info.date, style = t.bodySmall, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { (if (info.unfinished) info.processed else info.classified).toFloat() / info.total.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().height(8.dp), trackColor = c.surfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text(if (info.unfinished) "已处理 ${info.processed} / ${info.total} 份 · 已分类 ${info.classified} 份" else "已分类 ${info.classified}  ·  未分类 ${info.total - info.classified}  ·  共 ${info.total} 份", style = t.bodyMedium)
                    }
                }
            }
        }
        item { ActionRow(Icons.Rounded.History, "扫描历史", "继续中断的扫描或整理上次的结果", scans) }
        item { Text("文件管理", style = t.titleLarge, fontWeight = FontWeight.Bold) }
        item { ActionRow(Icons.Rounded.FolderOpen, "全部文件", "浏览手机中的共享文件", onOpenFiles) }
        item { ActionRow(Icons.Rounded.ContentCopy, "重复文件", "全部或按文件夹查重、恢复与撤销", onOpenDuplicate) }
        item { ActionRow(Icons.Rounded.History, "清理记录", "查看清理记录和执行结果", onOpenHistory) }
    }
}

