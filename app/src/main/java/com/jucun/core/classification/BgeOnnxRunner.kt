
package com.jucun.core.classification

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import kotlin.math.sqrt

class BgeOnnxRunner(context: Context) : AutoCloseable {

    private val environment = OrtEnvironment.getEnvironment()

    private val tokenizer = BgeTokenizer(context)

    private val session: OrtSession

    companion object {
        private const val INSTRUCTION =
            "为这个句子生成表示以用于检索相关文章："

        // 每段最多约80个字符，给特殊Token和指令留出空间
        private const val CHUNK_SIZE = 80
    }

    init {
        val modelFile = BgeAsset.prepare(context,"bge")
        session = OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            environment.createSession(modelFile.absolutePath,options)
        }
    }

    fun getEmbedding(
        text: String,
        addInstruction: Boolean = true
    ): FloatArray {

        if (text.isBlank()) {
            throw IllegalArgumentException("输入文本不能为空")
        }

        // 短文本保持原有处理方式
        if (text.length <= CHUNK_SIZE) {
            val inputText = if (addInstruction) {
                INSTRUCTION + text
            } else {
                text
            }

            return getSingleEmbedding(inputText)
        }

        // 长文本分段
        val chunks = splitTextIntoChunks(text)

        Log.d(
            "BgeChunk",
            "长文本分段：原文长度=${text.length}，分段数量=${chunks.size}"
        )

        val vectors = mutableListOf<FloatArray>()
        val weights = mutableListOf<Float>()

        for ((index, chunk) in chunks.withIndex()) {

            val inputText = if (addInstruction) {
                INSTRUCTION + chunk
            } else {
                chunk
            }

            val vector = getSingleEmbedding(inputText)

            vectors.add(vector)
            weights.add(chunk.length.toFloat())

            Log.d(
                "BgeChunk",
                "完成第${index + 1}/${chunks.size}段，长度=${chunk.length}"
            )
        }

        // 按各段字符长度加权汇总
        val dimension = vectors.first().size
        val combined = FloatArray(dimension)

        var totalWeight = 0f

        for (i in vectors.indices) {
            val weight = weights[i]
            totalWeight += weight

            for (j in 0 until dimension) {
                combined[j] += vectors[i][j] * weight
            }
        }

        for (i in combined.indices) {
            combined[i] /= totalWeight
        }

        return normalize(combined)
    }

    private fun getSingleEmbedding(
        inputText: String
    ): FloatArray {

        val encoded = tokenizer.encode(inputText)

        if (
            inputText == "C++实验报告.docx" ||
            inputText == "Chapter 6 Electric field.pdf" ||
            inputText == "商业计划书摘要.docx"
        ) {
            Log.d("BgeTokenCheck", "文件名：$inputText")
            Log.d(
                "BgeTokenCheck",
                "Android Token IDs：${encoded.inputIds.joinToString(",")}"
            )
            Log.d(
                "BgeTokenCheck",
                "Android Attention Mask：${encoded.attentionMask.joinToString(",")}"
            )
        }

        val idsTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.inputIds)
        )

        val maskTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.attentionMask)
        )

        val typeTensor = OnnxTensor.createTensor(
            environment,
            arrayOf(encoded.tokenTypeIds)
        )

        try {
            val inputs = mapOf(
                "input_ids" to idsTensor,
                "attention_mask" to maskTensor,
                "token_type_ids" to typeTensor
            )

            session.run(inputs.filterKeys { it in session.inputNames }).use { result ->

                val output = result
                    .get("last_hidden_state")
                    .get()
                    .value as Array<Array<FloatArray>>

                // 暂时保留原来的CLS池化方式
                val clsVector = output[0][0].clone()

                return normalize(clsVector)
            }

        } finally {
            idsTensor.close()
            maskTensor.close()
            typeTensor.close()
        }
    }

    private fun splitTextIntoChunks(
        text: String
    ): List<String> {

        val chunks = mutableListOf<String>()

        var start = 0

        val boundaries = charArrayOf(
            '。', '！', '？', '；',
            '.', '!', '?', ';',
            '\n', '\r'
        )

        while (start < text.length) {

            var end = minOf(
                start + CHUNK_SIZE,
                text.length
            )

            if (end < text.length) {

                // 避免切断一个Unicode代理对
                if (
                    end > start &&
                    Character.isHighSurrogate(text[end - 1])
                ) {
                    end--
                }

                // 尽量在标点或换行处断开
                val searchStart = start + CHUNK_SIZE / 2

                for (i in end - 1 downTo searchStart) {
                    if (text[i] in boundaries) {
                        end = i + 1
                        break
                    }
                }
            }

            val chunk = text.substring(start, end).trim()

            if (chunk.isNotEmpty()) {
                chunks.add(chunk)
            }

            start = end
        }

        return chunks
    }

    private fun normalize(
        vector: FloatArray
    ): FloatArray {

        var sum = 0.0

        for (value in vector) {
            sum += value * value
        }

        val norm = sqrt(sum).toFloat()

        if (norm == 0f) {
            return vector
        }

        return FloatArray(vector.size) { index ->
            vector[index] / norm
        }
    }

    override fun close() {
        session.close()
    }
}
