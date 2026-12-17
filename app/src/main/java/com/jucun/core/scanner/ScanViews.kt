package com.jucun.core.scanner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jucun.core.model.FileInfo
import java.util.Locale

// Only translate progress at the display boundary. ScanTasks uses the original stage names.
internal fun scanProgressText(stage: String): String {
    val action = when (stage.substringBefore(" · ")) {
        "校验" -> "检查文件"
        "复用历史" -> "检查上次的结果"
        "提取正文" -> "读取内容"
        "BGE 语义匹配" -> "匹配分类"
        "Qwen3 判别" -> "正在细读"
        else -> return stage
    }
    return action + stage.removePrefix(stage.substringBefore(" · "))
}

@Composable
internal fun ScanOptions(
    titles: List<String>, selected: Int, enabled: (Int) -> Boolean, choose: (Int) -> Unit
) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().selectableGroup().background(c.surfaceVariant, RoundedCornerShape(16.dp))
        .padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        titles.forEachIndexed { index, title ->
            val active = selected == index
            val available = enabled(index)
            val ink = when {
                !available -> c.onSurface.copy(alpha = .4f)
                active -> c.primary
                else -> c.onSurfaceVariant
            }
            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .background(if (active) c.surface else c.surfaceVariant)
                .selectable(active, enabled = available, role = Role.Tab, onClick = { choose(index) })
                .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = ink)
            }
        }
    }
}

@Composable
internal fun ScanResultRow(
    file: FileInfo, label: String, size: String, date: String, directory: String?,
    suggested: Suggestion?, enabled: Boolean, openFolder: () -> Unit, choose: () -> Unit
) {
    var details by remember(file.uri) { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val t = MaterialTheme.typography
    val pending = file.classificationStatus != "CLASSIFIED"
    val icon = when (file.name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> Icons.Rounded.PictureAsPdf
        "xlsx", "xls", "csv" -> Icons.Rounded.TableChart
        "pptx", "ppt" -> Icons.Rounded.Slideshow
        "jpg", "jpeg", "png" -> Icons.Rounded.Image
        else -> Icons.Rounded.Description
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).background(c.primaryContainer, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = c.primary, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(file.name, style = t.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = if (details) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(when {
                    file.classificationStatus == "NO_TEXT" -> "没读到正文，请选分类"
                    pending -> "待确认"
                    else -> label
                }, color = if (pending) c.onSurfaceVariant else c.primary, style = t.bodyMedium)
            }
        }
        if (suggested != null) Text("按你的习惯，建议选「${suggested.label.caption()}」",
            Modifier.padding(top = 8.dp), style = t.bodySmall, color = c.primary)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                .clickable(role = Role.Button) { details = !details }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(if (details) "收起" else "详情", style = t.labelLarge, color = c.onSurfaceVariant)
                Icon(if (details) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                    Modifier.size(20.dp), tint = c.onSurfaceVariant)
            }
            if (pending) FilledTonalButton(enabled = enabled, onClick = choose) { Text("选择分类") }
            else TextButton(enabled = enabled, onClick = choose) { Text("选择分类") }
        }
        if (details) {
            Column(Modifier.fillMaxWidth().background(c.surfaceVariant, MaterialTheme.shapes.medium)
                .padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$size  ·  $date", style = t.bodySmall, color = c.onSurfaceVariant)
                if (directory != null) {
                    Text(directory, style = t.bodySmall, color = c.onSurfaceVariant)
                    TextButton(enabled = enabled, onClick = openFolder) { Text("打开所在文件夹") }
                }
                val method = when (file.matchedKeyword) {
                    "CACHE" -> if (file.classificationReason == "沿用人工纠正") "沿用你上次选的分类" else "沿用上次分类"
                    "人工指定" -> "由你选择"
                    "BGE", "Qwen3", "正文规则" -> "按文件内容判断"
                    "文件名规则" -> "按文件名判断"
                    else -> if (pending) "需要你选择分类" else "分类依据"
                }
                Text(method, style = t.titleSmall)
                file.classificationReason?.takeUnless {
                    it in setOf("沿用人工纠正", "沿用历史分类", "用户选择")
                }?.let { reason ->
                    Text(reason.removePrefix("Qwen3 · ").removePrefix("BGE · ")
                        .removePrefix("正文规则 · ").removePrefix("文件名规则 · ")
                        .replace("与自定义分类的语义最接近", "和你设置的分类含义相近")
                        .replace("匹配分类知识库或自定义关键词", "内容里有这个分类的关键词"),
                        style = t.bodySmall, color = c.onSurfaceVariant)
                }
                if (suggested != null) Text("你把 ${suggested.count} 份名字含「${suggested.phrase}」的文件放在了同一类。",
                    style = t.bodySmall)
                var extra by remember { mutableStateOf(false) }
                TextButton(onClick = { extra = !extra }) { Text(if (extra) "收起更多信息" else "查看类型和评分") }
                if (extra) {
                    Text("文件类型：${file.mimeType ?: "未知"}", style = t.bodySmall)
                    if (file.matchedKeyword.isNotBlank()) Text("分类方式：" +
                        if (file.matchedKeyword == "CACHE") "沿用上次分类" else file.matchedKeyword, style = t.bodySmall)
                    if (file.confidence > 0f) Text("评分：${"%.3f".format(Locale.getDefault(), file.confidence)}", style = t.bodySmall)
                    file.bgeScores.entries.sortedByDescending { it.value }.forEach { (name, score) ->
                        Text("$name：${"%.4f".format(Locale.getDefault(),score)}", style = t.bodySmall)
                    }
                }
            }
        }
    }
}
