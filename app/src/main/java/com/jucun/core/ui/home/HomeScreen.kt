package com.jucun.core.ui.home

import coil.compose.AsyncImage
import com.jucun.core.R
import com.jucun.core.ui.theme.*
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
import androidx.compose.ui.graphics.*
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

private data class Summary(val id: String, val unfinished: Boolean, val processed: Int, val date: String, val total: Int, val classified: Int)

@Composable
fun HomeScreen(
    shortcut: (String)->Unit, locate: (String)->Unit,
    space: ()->Unit, organize: ()->Unit,
    dao: JucunDao,
    openScan: (String) -> Unit,
    scans: () -> Unit,
    onOpenScanner: (android.net.Uri?) -> Unit,
    onOpenDuplicate: (android.net.Uri?) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val issues by produceState(0,dao) {
        value = try { com.jucun.core.scanner.reconcileStorage(ctx) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { -1 }
    }
    val summary by produceState<Summary?>(null, dao, issues) {
        val row = dao.history().firstOrNull() ?: return@produceState
        value = Summary(row.session.scanId,row.session.unfinished,row.processed,
            SimpleDateFormat("MM 月 dd 日  HH:mm", Locale.CHINA).format(Date(row.session.startedAt)),
            row.total, row.classified)
    }
    val assistant = rememberAssistantCard(dao, onOpenScanner, onOpenDuplicate,locate)
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AccentIcon(Icons.Rounded.FolderSpecial,Accent.Blue,36.dp,true)
                Text("矩存", Modifier.padding(start = 8.dp).weight(1f), style = t.headlineSmall, fontWeight = FontWeight.Bold)
                FilledTonalIconButton(onClick = onOpenSettings,colors=IconButtonDefaults.filledTonalIconButtonColors(containerColor=c.surface,contentColor=c.onSurface)) { Icon(Icons.Rounded.Tune, "个性化设置") }
            }
        }
        item {
            Box(Modifier.fillMaxWidth().background(heroBrush(),RoundedCornerShape(24.dp))) {
                AsyncImage(model=R.drawable.jucun_folder,contentDescription=null,
                    modifier=Modifier.align(Alignment.CenterEnd).fillMaxWidth(.44f).aspectRatio(1f).padding(end=5.dp))
                Column(Modifier.fillMaxWidth(.62f).padding(start=20.dp,top=20.dp,bottom=18.dp)) {
                    Text("智能分类", color = c.onSurface, style = t.headlineSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text("先预览分类，再确认移动", color = c.onSurfaceVariant, style = t.bodySmall)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { onOpenScanner(null) }, colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                        Icon(Icons.Rounded.CenterFocusStrong, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("开始分类")
                    }
                }
            }
        }
        item {
            Surface(shape=MaterialTheme.shapes.extraLarge,color=c.surface) {
                Row(Modifier.fillMaxWidth().padding(vertical=5.dp)) {
                    @Composable fun Shortcut(title:String,icon:ImageVector,accent:Accent,action:()->Unit) {
                        Surface(onClick=action,modifier=Modifier.weight(1f),shape=MaterialTheme.shapes.large,color=c.surface) {
                            Column(Modifier.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                AccentIcon(icon,accent,40.dp)
                                Spacer(Modifier.height(6.dp))
                                Text(title,style=t.labelLarge)
                            }
                        }
                    }
                    Shortcut("最近",Icons.Rounded.Schedule,Accent.Blue) { shortcut("recent") }
                    Shortcut("收藏",Icons.Rounded.Star,Accent.Gold) { shortcut("stars") }
                    Shortcut("查重",Icons.Rounded.ContentCopy,Accent.Violet) { onOpenDuplicate(null) }
                    Shortcut("空间",Icons.Rounded.PieChart,Accent.Mint,space)
                }
            }
        }
        item {
            assistant()
        }
        if (issues != 0) item {
            ActionRow(Icons.Rounded.Warning,if (issues<0) "恢复记录暂时无法读取" else "$issues 份记录待核对","请查看整理历史或回收站",organize)
        }
        item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("最近扫描",Modifier.weight(1f),style=t.titleLarge,fontWeight=FontWeight.Bold)
                TextButton(onClick=scans) { Text("全部历史 ›") }
            }
            val info = summary
            Surface(onClick = { if (info == null) onOpenScanner(null) else openScan(info.id) },shape = RoundedCornerShape(20.dp), color = c.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text(when { info==null -> "暂无扫描记录"; info.unfinished -> "继续扫描 ›"; else -> "查看结果 ›" }, style = t.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    if (info == null) {
                        Text("扫描后，可以在这里继续整理文件。", style = t.bodyMedium, color = c.onSurfaceVariant)
                    } else {
                        Text(info.date, style = t.bodySmall, color = c.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(progress = { (if (info.unfinished) info.processed else info.classified).toFloat() / info.total.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth().height(6.dp), trackColor = c.surfaceVariant)
                        Spacer(Modifier.height(10.dp))
                        Text(if (info.unfinished) "已处理 ${info.processed} / ${info.total} 份 · 已分类 ${info.classified} 份" else "已分类 ${info.classified}  ·  未分类 ${info.total - info.classified}  ·  共 ${info.total} 份", style = t.bodyMedium)
                    }
                }
            }
        }

        item { ActionRow(Icons.Rounded.History, "清理记录", "查看清理过的文件", onOpenHistory) }
    }
}
