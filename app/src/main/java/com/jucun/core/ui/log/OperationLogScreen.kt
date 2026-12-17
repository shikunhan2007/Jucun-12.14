package com.jucun.core.ui.log



import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext

import com.jucun.core.database.CleanupRecord
import com.jucun.core.database.JucunDatabase

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OperationLogScreen(
    onBack: () -> Unit
) {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val dao = remember(context) {
        JucunDatabase.getDatabase(context).jucunDao()
    }

    var records by remember {
        mutableStateOf<List<CleanupRecord>>(emptyList())
    }

    var selectedFilter by remember {
        mutableStateOf("全部")
    }

    var selectedRecord by remember {
        mutableStateOf<CleanupRecord?>(null)
    }

    var showClearDialog by remember {
        mutableStateOf(false)
    }

    var isLoading by remember {
        mutableStateOf(false)
    }

    var status by remember {
        mutableStateOf("")
    }

    val successCount = records.count {
        it.operationType == "TRASH"
    }

    val failedCount = records.count {
        it.operationType == "RESTORE"
    }

    val filteredRecords = records.filter { record ->

        when (selectedFilter) {

            "移入回收站" ->
                record.operationType == "TRASH"

            "已恢复" ->
                record.operationType == "RESTORE"

            "历史" ->
                record.operationType !in setOf("TRASH","RESTORE")

            else -> true
        }
    }

    fun loadRecords() {
        scope.launch {

            isLoading = true

            try {
                records = withContext(Dispatchers.IO) {
                    dao.getAllCleanupRecords()
                }

                status = ""

            } catch (e: Exception) {
                status = "读取日志失败：${e.message}"

            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadRecords()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp)
    ) {

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {

            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }

            Text(
                text = "操作日志",
                style = MaterialTheme.typography.headlineSmall
            )

            IconButton(
                onClick = {
                    loadRecords()
                },
                enabled = !isLoading
            ) {
                Icon(Icons.Rounded.Refresh, "刷新")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 统计区域
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            LogStatCard(
                title = "操作总数",
                count = records.size,
                modifier = Modifier.weight(1f)
            )

            LogStatCard(
                title = "移入回收站",
                count = successCount,
                modifier = Modifier.weight(1f)
            )

            LogStatCard(
                title = "已恢复",
                count = failedCount,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            text = "历史操作记录",
            style = MaterialTheme.typography.titleMedium
        )

        Spacer(modifier = Modifier.height(8.dp))

        // 筛选区域
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {

            listOf(
                "全部",
                "移入回收站",
                "已恢复",
                "历史"
            ).forEach { filter ->

                FilterChip(
                    selected = selectedFilter == filter,
                    onClick = {
                        selectedFilter = filter
                    },
                    label = {
                        Text(filter)
                    }
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (status.isNotEmpty()) {
            Text(
                text = status,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (isLoading) {

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }

        } else if (filteredRecords.isEmpty()) {

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "暂无相关操作记录",
                    style = MaterialTheme.typography.bodyLarge
                )
            }

        } else {

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {

                items(
                    items = filteredRecords,
                    key = { it.id }
                ) { record ->

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedRecord = record
                            }
                    ) {

                        Column(
                            modifier = Modifier.padding(16.dp)
                        ) {

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {

                                Text(
                                    text = record.fileName,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f)
                                )

                                LogStatusBadge(
                                    operationType = record.operationType
                                )
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "文件大小：${formatLogSize(record.fileSize)}"
                            )

                            Text(
                                text = "操作时间：${formatLogTime(record.operationTime)}",
                                style = MaterialTheme.typography.bodySmall
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Text(
                                text = "点击查看详情",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = {
                showClearDialog = true
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = records.isNotEmpty() && !isLoading
        ) {
            Text("清空全部操作日志")
        }
    }

    // 操作详情弹窗
    selectedRecord?.let { record ->

        AlertDialog(
            onDismissRequest = {
                selectedRecord = null
            },

            title = {
                Text("操作记录详情")
            },

            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {

                    Text("文件名称：${record.fileName}")

                    Text("文件大小：${formatLogSize(record.fileSize)}")

                    Text("文件 URI：${record.fileUri}")

                    Text("操作类型：${record.operationType}")

                    Text("操作时间：${formatLogTime(record.operationTime)}")

                    Text("执行结果：${record.result}")
                }
            },

            confirmButton = {
                TextButton(
                    onClick = {
                        selectedRecord = null
                    }
                ) {
                    Text("关闭")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {

                        val recordId = record.id

                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    dao.deleteCleanupRecord(recordId)
                                }

                                selectedRecord = null
                                loadRecords()

                            } catch (e: Exception) {
                                status = "删除记录失败：${e.message}"
                            }
                        }
                    }
                ) {
                    Text("删除此记录")
                }
            }
        )
    }

    // 清空日志确认弹窗
    if (showClearDialog) {

        AlertDialog(
            onDismissRequest = {
                showClearDialog = false
            },

            title = {
                Text("确认清空日志？")
            },

            text = {
                Text(
                    "确定删除全部 ${records.size} 条操作记录吗？" +
                            "此操作不会删除手机中的原文件。"
                )
            },

            confirmButton = {

                TextButton(
                    onClick = {

                        scope.launch {

                            try {

                                withContext(Dispatchers.IO) {
                                    dao.deleteAllCleanupRecords()
                                }

                                records = emptyList()
                                selectedRecord = null
                                status = "操作日志已清空"

                            } catch (e: Exception) {

                                status = "清空失败：${e.message}"
                            }

                            showClearDialog = false
                        }
                    }
                ) {
                    Text("确认清空")
                }
            },

            dismissButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun LogStatCard(
    title: String,
    count: Int,
    modifier: Modifier = Modifier
) {

    Card(
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(12.dp)
        ) {

            Text(
                text = count.toString(),
                style = MaterialTheme.typography.headlineSmall
            )

            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun LogStatusBadge(
    operationType: String
) {

    val label = when (operationType) {
        "TRASH" -> "已回收"
        "RESTORE" -> "已恢复"
        "DELETE_SUCCESS" -> "已永久删除"
        "DELETE_FAILED" -> "删除失败"
        "PREVIEW_CONFIRMED" -> "预览确认"
        else -> "其他操作"
    }

    val color = when (operationType) {
        "DELETE_SUCCESS" -> MaterialTheme.colorScheme.primary
        "DELETE_FAILED" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }

    Surface(
        color = color.copy(alpha = 0.12f),
        shape = MaterialTheme.shapes.small
    ) {
        Text(
            text = label,
            color = color,
            modifier = Modifier.padding(
                horizontal = 8.dp,
                vertical = 4.dp
            ),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

private fun formatLogSize(size: Long): String {

    return when {

        size < 1024 -> "$size B"

        size < 1024 * 1024 -> String.format(
            Locale.getDefault(),
            "%.2f KB",
            size / 1024.0
        )

        else -> String.format(
            Locale.getDefault(),
            "%.2f MB",
            size / (1024.0 * 1024.0)
        )
    }
}

private fun formatLogTime(time: Long): String {

    if (time <= 0L) {
        return "未知"
    }

    return SimpleDateFormat(
        "yyyy-MM-dd HH:mm:ss",
        Locale.getDefault()
    ).format(Date(time))
}
