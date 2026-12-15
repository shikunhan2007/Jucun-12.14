package com.jucun.core.classification

import android.content.Context
import java.io.File

internal object BgeAsset {
    @Synchronized
    fun prepare(context: Context, model: String): File {
        val size = if (model == "bge") 94835369L else 133093490L
        val file = File(context.cacheDir, "${model}_model.onnx")
        if (file.length() == size) return file
        val temp = File.createTempFile(model,".tmp",context.cacheDir)
        try {
            context.assets.open("$model/model.onnx").use { src ->
                temp.outputStream().use { dst -> src.copyTo(dst, 256 * 1024) }
            }
            check(temp.length() == size && temp.renameTo(file)) { "BGE 模型缓存失败" }
            return file
        } finally { temp.delete() }
    }
}
