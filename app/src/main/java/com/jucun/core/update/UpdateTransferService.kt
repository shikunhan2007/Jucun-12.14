package com.jucun.core.update

import android.app.Service
import com.jucun.core.settings.SettingsPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.util.concurrent.Executors

/**
 * 核心 APK 的更新数据接收入口。
 *
 * 接收更新 APK 主动发送的模型或 ZIP 数据包，不提供核心 APK 用户文件、
 * OCR 结果、分类记录或 Room 数据库的读取接口。
 *
 * 数据包先写入核心 APK 私有目录中的临时文件，完成 SHA-256、
 * ZIP 结构和版本校验后，再原子改名为正式文件。
 */
class UpdateTransferService : Service() {

    private val worker = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val incomingMessenger: Messenger by lazy {
        Messenger(Handler(Looper.getMainLooper()) { message ->
            handleMessage(message)
            true
        })
    }

    override fun onBind(intent: Intent?): IBinder = incomingMessenger.binder

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun handleMessage(message: Message) {
        val callerUid = message.sendingUid

        if (!isTrustedUpdater(callerUid)) {
            reply(message, RESULT_DENIED, "调用方身份或签名验证失败", OP_UNKNOWN)
            return
        }

        when (message.what) {
            MSG_PING -> {
                val request = Message.obtain(message)
                worker.execute {
                    try {
                        val style = runCatching { runBlocking { SettingsPreferences(this@UpdateTransferService).settings.first() } }.getOrNull()
                        reply(request, RESULT_OK, "已连接矩存，签名验证通过", OP_PING, style)
                    } finally { request.recycle() }
                }
            }

            MSG_MODEL -> {
                val fd = getParcelFileDescriptor(message.data, KEY_PAYLOAD_PFD)
                    ?: return reply(message, RESULT_BAD_REQUEST, "无法读取模型", "model")
                val request = Message.obtain(message)
                worker.execute {
                    try {
                        ParcelFileDescriptor.AutoCloseInputStream(fd).use {
                            var last = -1
                            com.jucun.core.classification.QwenEngine.receive(this, it) { count ->
                                val pct = (count * 100 / com.jucun.protocol.ModelSpec.SIZE).toInt()
                                if (pct != last && pct < 100) {
                                    last = pct
                                    runCatching { request.replyTo?.send(Message.obtain(null,
                                        com.jucun.protocol.ModelSpec.PROGRESS, pct, 0)) }
                                }
                            }
                        }
                        reply(request, RESULT_OK, "增强模型已安装", "model")
                    } catch (e: Exception) {
                        reply(request, if (e is IllegalArgumentException) RESULT_BAD_REQUEST else RESULT_ERROR,
                            when (e) {
                                is IllegalArgumentException -> "模型校验未通过"
                                is IllegalStateException -> "请检查手机剩余空间后重试"
                                else -> "安装失败，请重试"
                            }, "model")
                    } finally { request.recycle() }
                }
            }

            MSG_PUSH_BUNDLE -> {
                val data = message.data
                val versionCode = data.getLong(KEY_VERSION_CODE, -1L)
                val versionName = data.getString(KEY_VERSION_NAME).orEmpty()
                val expectedSha256 = data.getString(KEY_SHA256).orEmpty()
                val descriptor = getParcelFileDescriptor(data, KEY_PAYLOAD_PFD)

                if (descriptor == null) {
                    reply(message, RESULT_BAD_REQUEST, "未收到有效的数据包文件描述符", OP_BUNDLE)
                    return
                }

                val request = Message.obtain(message)
                worker.execute {
                    val result = try {
                        BundleInstaller.receiveBundle(this,
                            descriptor = descriptor,
                            versionCode = versionCode,
                            versionName = versionName,
                            expectedSha256 = expectedSha256
                        )
                    } catch (e: Exception) {
                        TransferResult(
                            RESULT_ERROR,
                            "接收失败：${e.javaClass.simpleName}: ${e.message.orEmpty()}"
                        )
                    }

                    try { reply(request, result.code, result.detail, OP_BUNDLE) } finally { request.recycle() }
                }
            }

            else -> reply(
                message,
                RESULT_BAD_REQUEST,
                "不支持的通信指令",
                OP_UNKNOWN
            )
        }
    }

    private fun isTrustedUpdater(uid: Int): Boolean {
        if (uid < 0) return false

        val callerPackages = packageManager.getPackagesForUid(uid) ?: return false
        if (UPDATER_PACKAGE !in callerPackages) return false

        return try {
            packageManager.checkSignatures(packageName, UPDATER_PACKAGE) ==
                PackageManager.SIGNATURE_MATCH
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun reply(
        request: Message,
        resultCode: Int,
        detail: String,
        operation: String,
        style: com.jucun.core.settings.AppSettings? = null
    ) {
        val response = Message.obtain(null, MSG_RESULT).apply {
            arg1 = resultCode
            data = Bundle().apply {
                putString(KEY_DETAIL, detail)
                putString(KEY_OPERATION, operation)
                if (style != null) {
                    putString("theme", style.theme)
                    putString("color", style.color)
                    putString("fontSize", style.fontSize)
                }
            }
        }

        try {
            request.replyTo?.send(response)
        } catch (_: RemoteException) {
            // 对端可能已经退出，不影响核心 APK。
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelFileDescriptor(
        bundle: Bundle,
        key: String
    ): ParcelFileDescriptor? = bundle.getParcelable(key)

    companion object {
        const val UPDATER_PACKAGE = "com.jucun.update"

        const val MSG_PING = 1
        const val MSG_PUSH_BUNDLE = 2
        private const val MSG_MODEL = 3
        const val MSG_RESULT = 100

        const val RESULT_OK = 0
        const val RESULT_DENIED = 1
        const val RESULT_BAD_REQUEST = 2
        const val RESULT_OLD_VERSION = 3
        const val RESULT_ERROR = 4

        const val KEY_DETAIL = "detail"
        const val KEY_OPERATION = "operation"
        const val KEY_VERSION_CODE = "version_code"
        const val KEY_VERSION_NAME = "version_name"
        const val KEY_SHA256 = "sha256"
        const val KEY_PAYLOAD_PFD = "payload_pfd"

        private const val OP_PING = "ping"
        private const val OP_BUNDLE = "bundle"
        private const val OP_UNKNOWN = "unknown"

    }
}
