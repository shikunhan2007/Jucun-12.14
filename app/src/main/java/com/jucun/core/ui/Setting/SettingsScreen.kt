
package com.jucun.core.ui.settings

import androidx.compose.material.icons.rounded.*
import com.jucun.core.ui.theme.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.database.JucunDatabase
import com.jucun.core.database.UserProfile
import com.jucun.core.settings.SettingsPreferences
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    tools: @Composable () -> Unit = {},
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val dao = remember {
        JucunDatabase.getDatabase(context).jucunDao()
    }

    val preferences = remember {
        SettingsPreferences(context)
    }

    val settings by preferences.settings.collectAsState(
        initial = com.jucun.core.settings.AppSettings()
    )

    var identities by remember { mutableStateOf("") }
    var majors by remember { mutableStateOf("") }
    var occupations by remember { mutableStateOf("") }
    var lifeAreas by remember { mutableStateOf("") }

    var loaded by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        try {
            val profile = dao.getUserProfile()

            if (profile != null) {
                identities = profile.identities
                majors = profile.majors
                occupations = profile.occupations
                lifeAreas = profile.lifeAreas
            }
            loaded = true
        } catch (e: Exception) {
            message = "读取用户资料失败：${e.message}"
            loaded = true
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("个性化设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {

            Surface(shape=MaterialTheme.shapes.extraLarge,color=MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)) {
                    BlockTitle(Icons.Rounded.VerifiedUser,Accent.Mint,"隐私与权限","文件内容在本机处理",solid=true)
                    BlockTitle(Icons.Rounded.PhoneAndroid,Accent.Blue,"矩存主应用","没有直接联网权限。只在你确认后移动或清理文件。")
                    BlockTitle(Icons.Rounded.CloudDownload,Accent.Sky,"矩存更新","可联网下载模型，不申请全盘文件权限。手动导入仅访问你选中的文件。")
                }
            }
            Spacer(Modifier.height(20.dp))
            BlockTitle(Icons.Rounded.Palette,Accent.Violet,"界面设置")

            Spacer(Modifier.height(12.dp))

            Text("主题模式")

            listOf(
                "SYSTEM" to "跟随系统",
                "LIGHT" to "浅色模式",
                "DARK" to "深色模式"
            ).forEach { (value, label) ->
                val active = settings.theme == value
                Spacer(Modifier.height(6.dp))
                Surface(onClick = { scope.launch { preferences.setTheme(value) } },
                    shape = MaterialTheme.shapes.medium,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        AccentIcon(when(value) {
                            "SYSTEM" -> Icons.Rounded.BrightnessAuto
                            "DARK" -> Icons.Rounded.DarkMode
                            else -> Icons.Rounded.LightMode
                        },when(value) { "DARK"->Accent.Violet; "LIGHT"->Accent.Gold; else->Accent.Sky },32.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(label, Modifier.weight(1f))
                        RadioButton(selected = active, onClick = null)
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp)
            )

            Text("主题颜色")

            listOf(
                "BLUE" to "蓝色",
                "GREEN" to "绿色",
                "PURPLE" to "紫色",
                "ORANGE" to "橙色"
            ).forEach { (value, label) ->
                val active = settings.color == value
                Spacer(Modifier.height(6.dp))
                Surface(onClick = { scope.launch { preferences.setColor(value) } },
                    shape = MaterialTheme.shapes.medium,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        val swatch = when (value) {
                            "GREEN" -> Color(0xFF147151)
                            "PURPLE" -> Color(0xFF7045BB)
                            "ORANGE" -> Color(0xFFB54B0A)
                            else -> Color(0xFF285AD1)
                        }
                        Box(Modifier.size(18.dp).background(swatch, CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(label, Modifier.weight(1f))
                        RadioButton(selected = active, onClick = null)
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp)
            )

            Text("字体大小")

            listOf(
                "SMALL" to "小",
                "MEDIUM" to "中",
                "LARGE" to "大"
            ).forEach { (value, label) ->
                val active = settings.fontSize == value
                Spacer(Modifier.height(6.dp))
                Surface(onClick = { scope.launch { preferences.setFontSize(value) } },
                    shape = MaterialTheme.shapes.medium,
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f))
                        RadioButton(selected = active, onClick = null)
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp)
            )

            BlockTitle(Icons.Rounded.Notifications,Accent.Gold,"通知设置")

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement =
                    Arrangement.SpaceBetween
            ) {
                Text("允许应用通知")
                Switch(
                    checked = settings.notifications,
                    onCheckedChange = { checked ->
                        scope.launch {
                            preferences.setNotifications(checked)
                        }
                    }
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 16.dp)
            )

            BlockTitle(Icons.Rounded.Person,Accent.Blue,"个人资料")

            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = identities,
                onValueChange = { identities = it },
                label = { Text("身份") },
                placeholder = {
                    Text("例如：在校学生、教师")
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = majors,
                onValueChange = { majors = it },
                label = { Text("专业") },
                placeholder = {
                    Text("例如：计算机科学与技术")
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = occupations,
                onValueChange = { occupations = it },
                label = { Text("职业") },
                placeholder = {
                    Text("例如：学生、程序员")
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = lifeAreas,
                onValueChange = { lifeAreas = it },
                label = { Text("生活领域") },
                placeholder = {
                    Text("例如：学习、工作、旅行")
                },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(12.dp))

            Button(
                enabled = loaded,
                onClick = {
                    scope.launch {
                        try {
                            dao.saveUserProfile(
                                UserProfile(
                                    id = 1,
                                    identities = identities,
                                    majors = majors,
                                    occupations = occupations,
                                    lifeAreas = lifeAreas,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            message = "个人资料保存成功"
                        } catch (e: Exception) {
                            message = "保存失败：${e.message}"
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("保存个人资料")
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 24.dp)
            )

            Text(
                "隐私与数据",
                style = MaterialTheme.typography.titleLarge
            )

            Text(
                "矩存优先在本地处理文件信息。" +
                        "用户文件不会因为设置页面而自动上传。",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(Modifier.height(20.dp))

            OutlinedButton(
                onClick = {
                    showResetDialog = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("重置应用偏好设置")
            }

            if (message.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(message)
            }

            var expanded by remember { mutableStateOf(false) }
            TextButton(onClick = { expanded = !expanded }) {
                Text(if (expanded) "收起开发工具" else "开发工具")
            }
            if (expanded) tools()
            Spacer(Modifier.height(40.dp))
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = {
                showResetDialog = false
            },
            title = {
                Text("重置设置")
            },
            text = {
                Text(
                    "确定恢复默认主题、颜色、字体和通知设置吗？" +
                            "个人资料和文件扫描记录不会删除。"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            preferences.reset()
                            message = "应用偏好设置已恢复默认值"
                            showResetDialog = false
                        }
                    }
                ) {
                    Text("确定重置")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showResetDialog = false
                    }
                ) {
                    Text("取消")
                }
            }
        )
    }
}
