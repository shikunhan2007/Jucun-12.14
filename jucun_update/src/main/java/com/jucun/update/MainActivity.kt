package com.jucun.update

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.jucun.update.ui.theme.JucunTheme
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var coreMessenger: Messenger? = null
    private var isBound = false

    private var connectionStatus by mutableStateOf("尚未连接核心 APK")
    private var handshakeStatus by mutableStateOf("等待测试")
    private var transferStatus by mutableStateOf("尚未发送更新数据包")

    private val replyMessenger = Messenger(
        Handler(Looper.getMainLooper()) { message ->
            if (message.what == MSG_RESULT) {
                val detail = message.data.getString(KEY_DETAIL).orEmpty()
                when (message.data.getString(KEY_OPERATION)) {
                    OP_BUNDLE -> transferStatus = resultText(message.arg1, detail)
                    else -> handshakeStatus = resultText(message.arg1, detail)
                }
            }
            true
        }
    )

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            coreMessenger = binder?.let { Messenger(it) }
            connectionStatus = if (coreMessenger != null) {
                "已连接核心 APK 通信服务"
            } else {
                "连接失败：未取得服务 Binder"
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            coreMessenger = null
            connectionStatus = "核心 APK 服务连接已断开"
        }

        override fun onBindingDied(name: ComponentName?) {
            coreMessenger = null
            connectionStatus = "绑定失效，请重新启动更新 APK"
        }

        override fun onNullBinding(name: ComponentName?) {
            coreMessenger = null
            connectionStatus = "核心 APK 未提供通信服务"
        }
    }

    override fun onStart() {
        super.onStart()

        val intent = Intent().setComponent(
            ComponentName(CORE_PACKAGE, CORE_SERVICE)
        )

        isBound = try {
            bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (_: SecurityException) {
            connectionStatus = "绑定被拒绝：请检查两个 APK 是否使用同一签名证书"
            false
        }

        if (!isBound && connectionStatus.startsWith("尚未")) {
            connectionStatus = "无法绑定核心 APK；请确认核心 APK 已安装"
        }
    }

    override fun onStop() {
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
        coreMessenger = null
        super.onStop()
    }

    private fun sendPing() {
        val service = coreMessenger
        if (service == null) {
            handshakeStatus = "尚未连接，请确认核心 APK 已安装并稍后重试"
            return
        }

        val request = Message.obtain(null, MSG_PING).apply {
            replyTo = replyMessenger
        }

        try {
            service.send(request)
            handshakeStatus = "PING 已发送，等待核心 APK 响应……"
        } catch (_: RemoteException) {
            handshakeStatus = "发送失败：核心 APK 通信服务不可用"
        } catch (_: SecurityException) {
            handshakeStatus = "发送失败：签名权限验证未通过"
        }
    }

    private fun sendUpdateBundle(
        uri: Uri,
        versionCodeText: String,
        versionName: String
    ) {
        val service = coreMessenger
        if (service == null) {
            transferStatus = "尚未连接核心 APK，请稍后重试"
            return
        }

        val versionCode = versionCodeText.toLongOrNull()
        if (versionCode == null || versionCode <= 0L) {
            transferStatus = "版本号必须是大于 0 的整数"
            return
        }

        if (versionName.isBlank() || versionName.length > 80) {
            transferStatus = "请输入有效版本名称（最多 80 个字符）"
            return
        }

        lifecycleScope.launch {
            transferStatus = "正在计算 SHA-256 并准备发送……"

            try {
                val sha256 = withContext(Dispatchers.IO) {
                    calculateSha256(uri)
                }

                val descriptor = contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IllegalStateException("无法打开所选文件")

                val request = Message.obtain(null, MSG_PUSH_BUNDLE).apply {
                    replyTo = replyMessenger
                    data = Bundle().apply {
                        putLong(KEY_VERSION_CODE, versionCode)
                        putString(KEY_VERSION_NAME, versionName.trim())
                        putString(KEY_SHA256, sha256)
                        putParcelable(KEY_PAYLOAD_PFD, descriptor)
                    }
                }

                try {
                    service.send(request)
                    transferStatus = "数据包已发送，核心 APK 正在校验并安全写入……"
                } finally {
                    // Messenger 发送时 Binder 已复制文件描述符；关闭本进程持有的副本。
                    descriptor.close()
                }
            } catch (e: Exception) {
                transferStatus = "发送准备失败：${e.javaClass.simpleName}: ${e.message.orEmpty()}"
            }
        }
    }

    private suspend fun calculateSha256(uri: Uri): String =
        withContext(Dispatchers.IO) {
            val digest = MessageDigest.getInstance("SHA-256")
            contentResolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            } ?: throw IllegalStateException("无法读取所选文件")

            digest.digest().joinToString("") { "%02x".format(it) }
        }

    private fun resultText(code: Int, detail: String): String {
        return when (code) {
            RESULT_OK -> "成功：$detail"
            RESULT_DENIED -> "身份验证失败：$detail"
            RESULT_BAD_REQUEST -> "请求无效：$detail"
            RESULT_OLD_VERSION -> "版本被拒绝：$detail"
            else -> "失败：$detail"
        }
    }

    private fun displayName(uri: Uri): String {
        var name = "已选择 ZIP 数据包"
        val cursor: Cursor? = contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )
        cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) name = it.getString(index) ?: name
            }
        }
        return name
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContent {
            var selectedUri by remember { mutableStateOf<Uri?>(null) }
            var selectedName by remember { mutableStateOf("尚未选择文件") }
            var versionCode by remember { mutableStateOf("1") }
            var versionName by remember { mutableStateOf("1.0") }

            val filePicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    selectedUri = uri
                    selectedName = displayName(uri)
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {
                        // 某些 DocumentsProvider 不支持持久授权；当前选择仍可立即读取。
                    }
                }
            }

            JucunTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState())
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.Start
                    ) {
                        Text("矩存更新组件", style = MaterialTheme.typography.headlineSmall)
                        Text("核心 APK：$CORE_PACKAGE")
                        Text("更新 APK：$packageName")
                        Text(connectionStatus)

                        Button(onClick = { sendPing() }) {
                            Text("测试与核心 APK 通信")
                        }
                        Text(handshakeStatus)

                        Text("更新数据包传输", style = MaterialTheme.typography.titleMedium)
                        Button(onClick = { filePicker.launch(arrayOf("application/zip", "application/octet-stream")) }) {
                            Text("选择 ZIP 更新数据包")
                        }
                        Text(selectedName)

                        OutlinedTextField(
                            value = versionCode,
                            onValueChange = { versionCode = it.filter(Char::isDigit).take(18) },
                            label = { Text("数据包版本号（必须高于已接收版本）") },
                            singleLine = true
                        )

                        OutlinedTextField(
                            value = versionName,
                            onValueChange = { versionName = it.take(80) },
                            label = { Text("版本名称") },
                            singleLine = true
                        )

                        Button(
                            enabled = selectedUri != null,
                            onClick = {
                                selectedUri?.let {
                                    sendUpdateBundle(it, versionCode, versionName)
                                }
                            }
                        ) {
                            Text("发送更新数据包到核心 APK")
                        }

                        Text(transferStatus)

                        Text(
                            "安全说明：更新 APK 只发送用户主动选择的 ZIP 数据包。核心 APK 在自己的私有目录中完成身份、版本、SHA-256 和 ZIP 结构校验；不会向更新 APK 开放用户文件、OCR、分类记录或数据库。",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    companion object {
        private const val CORE_PACKAGE = "com.jucun.core"
        private const val CORE_SERVICE = "com.jucun.core.update.UpdateTransferService"

        private const val MSG_PING = 1
        private const val MSG_PUSH_BUNDLE = 2
        private const val MSG_RESULT = 100

        private const val RESULT_OK = 0
        private const val RESULT_DENIED = 1
        private const val RESULT_BAD_REQUEST = 2
        private const val RESULT_OLD_VERSION = 3

        private const val KEY_DETAIL = "detail"
        private const val KEY_OPERATION = "operation"
        private const val KEY_VERSION_CODE = "version_code"
        private const val KEY_VERSION_NAME = "version_name"
        private const val KEY_SHA256 = "sha256"
        private const val KEY_PAYLOAD_PFD = "payload_pfd"

        private const val OP_BUNDLE = "bundle"
    }
}
