
package com.jucun.core.util

import android.content.Context
import android.net.Uri
import java.security.MessageDigest

object Sha256Utils {

    /**
     * 根据文件 URI 计算 SHA-256
     */
    fun calculateSha256(
        context: Context,
        uri: Uri,
        checkActive: () -> Unit = {}
    ): String? {

        return try {

            val inputStream = context.contentResolver.openInputStream(uri)
                ?: return null

            inputStream.use { input ->

                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(8 * 1024)

                while (true) {

                    checkActive()
                    val bytesRead = input.read(buffer)

                    if (bytesRead == -1) {
                        break
                    }

                    digest.update(buffer, 0, bytesRead)
                }

                digest.digest().joinToString("") { byte ->
                    "%02x".format(byte)
                }
            }

        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {

            null
        }
    }
}
