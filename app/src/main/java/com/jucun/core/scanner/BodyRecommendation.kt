package com.jucun.core.scanner

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jucun.core.model.FileInfo
import kotlinx.coroutines.*

/** Reads current results only, never opens a historical path outside this scan. */
@Composable
internal fun BodyRecommendation(
    file: FileInfo, files: List<FileInfo>, examples: List<Habit>, labels: Set<CategoryKey>,
    save: (List<Habit>) -> Unit, choose: (CategoryKey?) -> Unit
) {
    val context = LocalContext.current
    var running by remember(file.uri) { mutableStateOf(false) }
    var message by remember(file.uri) { mutableStateOf("") }
    if (examples.size < 2) {
        Text("手动修改至少两份相似文件的分类后，就能比较正文。",style = MaterialTheme.typography.bodySmall)
        return
    }
    if (running) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        TextButton(onClick = { running = false; message = "已取消比较" }) { Text("取消正文比较") }
        LaunchedEffect(file.uri) {
            try {
                val snapshot = examples
                val (query, updated) = withContext(Dispatchers.IO) {
                    val missing = snapshot.filter { it.vector == null && it.label in labels }.map { it.id }.toSet()
                    val sources = mutableMapOf<String, FileInfo>()
                    if (missing.isNotEmpty()) for (candidate in files) {
                        ensureActive()
                        if (candidate.uri == file.uri || candidate.classificationStatus != "CLASSIFIED") continue
                        val id = habitId(candidate.uri)
                        if (id in missing) sources[id] = candidate
                    }
                    HabitEmbeddings(context.applicationContext).use { engine ->
                        val vector = engine.embed(file) ?: return@withContext null to snapshot
                        var budget = 12
                        val learned = snapshot.map { sample ->
                            ensureActive()
                            val source = sources[sample.id]
                            if (source != null && source.name == sample.name &&
                                sample.label == (source.category to source.subCategory) && budget > 0) {
                                budget--
                                sample.copy(vector = engine.embed(source))
                            } else sample
                        }
                        vector to learned
                    }
                }
                ensureActive()
                if (query == null) {
                    message = "这份文件未能提取正文特征，可直接手动选择。"
                } else {
                    if (updated != snapshot) save(updated)
                    val usable = updated.filter { it.label in labels && it.vector?.size == query.size }
                    val best = bodyMatch(query,usable,labels)
                    message = when {
                        usable.size < 2 -> "同语种样本不足。请把已纠正的文件和新文件放在同一次扫描中。"
                        best == null -> "相似程度不足或分类有分歧，建议手动选择。"
                        best.label == (file.category to file.subCategory) -> "与 ${best.count} 份样本的正文相似，当前分类已一致。"
                        else -> "与 ${best.count} 份已纠正文件的正文相似，建议「${best.label.caption()}」。"
                    }
                    choose(best?.label?.takeUnless { it == (file.category to file.subCategory) })
                }
            } catch (e: CancellationException) { throw e }
              catch (_: Exception) { message = "比较失败，请检查文件权限或手动选择。" }
            finally { running = false }
        }
    } else {
        TextButton(onClick = { running = true; message = ""; choose(null) }) { Text("按正文推荐") }
    }
    Text(message.ifBlank { "本机 BGE 比较同语种正文，每次最多补学 12 份当前列表的纠正样本。只保存样本向量，不保存正文。" },
        style = MaterialTheme.typography.bodySmall)
}
