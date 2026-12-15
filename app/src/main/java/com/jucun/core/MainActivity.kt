
package com.jucun.core

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jucun.core.classification.CategoryEvaluationRunner
import com.jucun.core.classification.BgeClassifier
import com.jucun.core.database.JucunDatabase
import com.jucun.core.navigation.AppNavigation
import com.jucun.core.settings.SettingsPreferences
import com.jucun.core.ui.theme.JucunTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current

            // 获取 Room 数据库及 DAO
            val dao = remember {
                JucunDatabase.getDatabase(context).jucunDao()
            }

            // 读取应用设置
            val preferences = remember {
                SettingsPreferences(context)
            }

            val settings by preferences.settings.collectAsState(
                initial = com.jucun.core.settings.AppSettings()
            )

            // 分类测试状态
            var report by remember {
                mutableStateOf<String?>(null)
            }

            var isRunning by remember {
                mutableStateOf(false)
            }

            val scope = rememberCoroutineScope()

            JucunTheme(
                theme = settings.theme,
                color = settings.color,
                fontSize = settings.fontSize
            ) {
                AppNavigation(dao = dao) {
                    // 原有分类测试按钮
                    Button(
                        onClick = {
                            if (!isRunning) {
                                scope.launch {
                                    isRunning = true

                                    try {
                                        report = withContext(Dispatchers.IO) {
                                            CategoryEvaluationRunner.run(context)
                                        }
                                    } finally {
                                        isRunning = false
                                    }
                                }
                            }
                        },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (isRunning) "测试运行中..."
                            else "运行分类测试"
                        )
                    }

                    // 新增英文模型测试按钮
                    Button(
                        onClick = {
                            if (!isRunning) {
                                scope.launch {
                                    isRunning = true

                                    try {
                                        report = withContext(Dispatchers.IO) {
                                            try {
                                                BgeClassifier(context).use { classifier ->
                                                    val dimension =
                                                        classifier.testEnglishModel()

                                                    "英文模型推理成功！\n\n" +
                                                            "测试文本：Chapter 2 Newton's laws\n" +
                                                            "Embedding维度：$dimension\n" +
                                                            "预期维度：384\n" +
                                                            "结果：" +
                                                            if (dimension == 384) {
                                                                "通过"
                                                            } else {
                                                                "维度异常"
                                                            }
                                                }
                                            } catch (e: Exception) {
                                                "英文模型推理失败：\n" +
                                                        "${e.javaClass.simpleName}\n" +
                                                        "${e.message}"
                                            }
                                        }
                                    } finally {
                                        isRunning = false
                                    }
                                }
                            }
                        },
                        enabled = !isRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            if (isRunning) "测试运行中..."
                            else "测试英文模型"
                        )
                    }
                }

                // 显示测试报告
                if (report != null) {
                    AlertDialog(
                        onDismissRequest = {
                            report = null
                        },
                        title = {
                            Text("矩存分类测试报告")
                        },
                        text = {
                            Column(
                                modifier = Modifier
                                    .heightIn(max = 420.dp)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                Text(report.orEmpty())
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    report = null
                                }
                            ) {
                                Text("关闭")
                            }
                        }
                    )
                }
            }
        }
    }
}
