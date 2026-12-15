package com.jucun.core.classification

import android.content.Context
import android.util.Log
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import kotlin.math.sqrt

class BgeEnglishOnnxRunner(context: Context) : AutoCloseable {

    private val environment = OrtEnvironment.getEnvironment()

    private val tokenizer = BgeEnglishTokenizer(context)

    fun testEmbedding(): Int {
        val embedding = getEmbedding(
            "Chapter 2 Newton's laws",
            addInstruction = true
        )

        return embedding.size
    }

    private val session: OrtSession

    companion object {
        private const val INSTRUCTION =
            "Represent this sentence for searching relevant passages: "

        private const val CHUNK_SIZE = 80
    }

    init {
        val modelFile = BgeAsset.prepare(context,"bge_en")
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
            throw IllegalArgumentException("Input text cannot be empty")
        }

        if (text.length <= CHUNK_SIZE) {
            val inputText = if (addInstruction) {
                INSTRUCTION + text
            } else {
                text
            }

            return getSingleEmbedding(inputText)
        }

        val chunks = splitTextIntoChunks(text)

        Log.d(
            "BgeEnglishChunk",
            "Long text length=${text.length}, chunks=${chunks.size}"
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
                "BgeEnglishChunk",
                "Completed chunk ${index + 1}/${chunks.size}"
            )
        }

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

                // BGE-small-en-v1.5 使用 CLS pooling
                val clsVector = output[0][0].clone()

                if (clsVector.size != 384) {
                    throw IllegalStateException(
                        "Unexpected English embedding dimension: ${clsVector.size}"
                    )
                }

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
            '.', '!', '?', ';',
            '\n', '\r'
        )

        while (start < text.length) {

            var end = minOf(
                start + CHUNK_SIZE,
                text.length
            )

            if (end < text.length) {

                if (
                    end > start &&
                    Character.isHighSurrogate(text[end - 1])
                ) {
                    end--
                }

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