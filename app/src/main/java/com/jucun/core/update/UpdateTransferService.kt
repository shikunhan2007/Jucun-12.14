package com.jucun.core.update

import android.app.Service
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.zip.ZipFile

/**
 * 核心 APK 的更新数据接收入口。
 *
 * 只接收更新 APK 主动发送的 ZIP 数据包，不提供核心 APK 用户文件、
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
            MSG_PING -> reply(
                message,
                RESULT_OK,
                "核心 APK 已响应；签名身份验证通过",
                OP_PING
            )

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

                worker.execute {
                    val result = try {
                        receiveBundle(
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

                    reply(message, result.code, result.detail, OP_BUNDLE)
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

    private fun receiveBundle(
        descriptor: ParcelFileDescriptor,
        versionCode: Long,
        versionName: String,
        expectedSha256: String
    ): TransferResult {
        if (versionCode <= 0L) {
            descriptor.close()
            return TransferResult(RESULT_BAD_REQUEST, "版本号必须是大于 0 的整数")
        }

        if (!expectedSha256.matches(Regex("^[0-9a-fA-F]{64}$"))) {
            descriptor.close()
            return TransferResult(RESULT_BAD_REQUEST, "SHA-256 格式不正确")
        }

        if (versionName.length > 80) {
            descriptor.close()
            return TransferResult(RESULT_BAD_REQUEST, "版本名称过长")
        }

        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val currentVersion = prefs.getLong(KEY_INSTALLED_VERSION, 0L)
        if (versionCode <= currentVersion) {
            descriptor.close()
            return TransferResult(
                RESULT_OLD_VERSION,
                "拒绝旧版本或重复版本：当前版本 $currentVersion，收到版本 $versionCode"
            )
        }

        val updateDir = File(filesDir, UPDATE_DIRECTORY)
        if (!updateDir.exists() && !updateDir.mkdirs()) {
            descriptor.close()
            return TransferResult(RESULT_ERROR, "无法创建核心 APK 私有更新目录")
        }

        val tempFile = File(updateDir, "bundle-$versionCode.tmp")
        val finalFile = File(updateDir, "bundle-$versionCode.zip")
        if (tempFile.exists()) tempFile.delete()

        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        try {
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > MAX_BUNDLE_BYTES) {
                            throw IllegalArgumentException("数据包超过 ${MAX_BUNDLE_BYTES / 1024 / 1024} MB 限制")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }

            if (totalBytes == 0L) {
                throw IllegalArgumentException("数据包为空")
            }

            val actualSha256 = digest.digest().joinToString("") {
                "%02x".format(it)
            }

            if (!actualSha256.equals(expectedSha256, ignoreCase = true)) {
                throw SecurityException("SHA-256 不匹配，数据可能损坏或被篡改")
            }

            validateZipArchive(tempFile)

            // 临时文件和正式文件位于同一目录，优先使用原子改名。
            if (finalFile.exists() && !finalFile.delete()) {
                throw IllegalStateException("无法替换同版本目标文件")
            }
            if (!tempFile.renameTo(finalFile)) {
                throw IllegalStateException("无法将已验证的数据包提交为正式文件")
            }

            val committed = prefs.edit()
                .putLong(KEY_INSTALLED_VERSION, versionCode)
                .putString(KEY_INSTALLED_VERSION_NAME, versionName)
                .putString(KEY_INSTALLED_SHA256, actualSha256)
                .putString(KEY_INSTALLED_FILE, finalFile.name)
                .commit()

            if (!committed) {
                finalFile.delete()
                throw IllegalStateException("版本记录写入失败，已撤销本次文件提交")
            }

            return TransferResult(
                RESULT_OK,
                "数据包接收并验证成功；版本 $versionCode；大小 $totalBytes 字节；SHA-256 校验通过"
            )
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    /**
     * 只验证 ZIP，不解压、不执行其中内容。
     * 同时拒绝绝对路径和包含 .. 的路径，避免后续解压时出现路径穿越。
     */
    private fun validateZipArchive(file: File) {
        ZipFile(file).use { zip ->
            val entries = zip.entries()
            var entryCount = 0
            var expandedBytes = 0L
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCount++

                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("ZIP 文件条目数量过多")
                }

                val name = entry.name
                val segments = name.split("/")
                if (
                    name.startsWith("/") ||
                    name.contains('\\') ||
                    name.contains('\u0000') ||
                    name.contains(':') ||
                    segments.any { it == ".." || it == "." }
                ) {
                    throw SecurityException("ZIP 中包含不安全路径：$name")
                }

                if (!entry.isDirectory) {
                    zip.getInputStream(entry).use { input ->
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            expandedBytes += count
                            if (expandedBytes > MAX_EXPANDED_BYTES) {
                                throw IllegalArgumentException("ZIP 解压后数据量超过限制")
                            }
                        }
                    }
                }
            }

            if (entryCount == 0) {
                throw IllegalArgumentException("ZIP 文件没有任何条目")
            }
        }
    }

    private fun reply(
        request: Message,
        resultCode: Int,
        detail: String,
        operation: String
    ) {
        val response = Message.obtain(null, MSG_RESULT).apply {
            arg1 = resultCode
            data = Bundle().apply {
                putString(KEY_DETAIL, detail)
                putString(KEY_OPERATION, operation)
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

    private data class TransferResult(
        val code: Int,
        val detail: String
    )

    companion object {
        const val UPDATER_PACKAGE = "com.jucun.update"

        const val MSG_PING = 1
        const val MSG_PUSH_BUNDLE = 2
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

        private const val PREFS_NAME = "jucun_update_bundle_state"
        private const val KEY_INSTALLED_VERSION = "installed_version_code"
        private const val KEY_INSTALLED_VERSION_NAME = "installed_version_name"
        private const val KEY_INSTALLED_SHA256 = "installed_sha256"
        private const val KEY_INSTALLED_FILE = "installed_file"

        private const val UPDATE_DIRECTORY = "received_update_bundles"
        private const val MAX_BUNDLE_BYTES = 100L * 1024L * 1024L
        private const val MAX_EXPANDED_BYTES = 512L * 1024L * 1024L
        private const val MAX_ZIP_ENTRIES = 10_000
    }
}
