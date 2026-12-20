package com.jucun.core.update

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile
import com.jucun.core.update.UpdateTransferService.Companion.RESULT_OK
import com.jucun.core.update.UpdateTransferService.Companion.RESULT_OLD_VERSION
import com.jucun.core.update.UpdateTransferService.Companion.RESULT_BAD_REQUEST
import com.jucun.core.update.UpdateTransferService.Companion.RESULT_ERROR

internal data class TransferResult(val code: Int, val detail: String)

internal object BundleInstaller {
    fun installed(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        .getLong(KEY_INSTALLED_VERSION, 0L)

    private const val PREFS_NAME = "jucun_update_bundle_state"
    private const val KEY_INSTALLED_VERSION = "installed_version_code"
    private const val KEY_INSTALLED_VERSION_NAME = "installed_version_name"
    private const val KEY_INSTALLED_SHA256 = "installed_sha256"
    private const val KEY_INSTALLED_FILE = "installed_file"

    private const val UPDATE_DIRECTORY = "received_update_bundles"
    const val MAX_BUNDLE_BYTES = 100L * 1024L * 1024L
    private const val MAX_EXPANDED_BYTES = 512L * 1024L * 1024L
    private const val MAX_ZIP_ENTRIES = 10_000

    @Synchronized
    fun receiveBundle(
        context: Context,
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

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val currentVersion = prefs.getLong(KEY_INSTALLED_VERSION, 0L)
        if (versionCode <= currentVersion) {
            descriptor.close()
            return TransferResult(
                RESULT_OLD_VERSION,
                "拒绝旧版本或重复版本：当前版本 $currentVersion，收到版本 $versionCode"
            )
        }

        val updateDir = File(context.filesDir, UPDATE_DIRECTORY)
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
    internal fun validateZipArchive(file: File) {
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

}
