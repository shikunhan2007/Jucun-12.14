
package com.jucun.core.classification

import android.content.Context
import java.text.Normalizer
import java.util.Locale

class BgeEnglishTokenizer(
    context: Context,
    private val maxLength: Int = 128
) {

    private val vocabulary: Map<String, Int>

    private val unkToken = "[UNK]"
    private val padToken = "[PAD]"
    private val clsToken = "[CLS]"
    private val sepToken = "[SEP]"

    private val unkTokenId: Int
    private val padTokenId: Int
    private val clsTokenId: Int
    private val sepTokenId: Int

    init {
        vocabulary = loadVocabulary(context)

        unkTokenId = vocabulary[unkToken] ?: 100
        padTokenId = vocabulary[padToken] ?: 0
        clsTokenId = vocabulary[clsToken] ?: 101
        sepTokenId = vocabulary[sepToken] ?: 102
    }

    private fun loadVocabulary(context: Context): Map<String, Int> {
        val result = mutableMapOf<String, Int>()

        context.assets.open("bge_en/vocab.txt").bufferedReader().useLines { lines ->
            lines.forEachIndexed { index, token ->
                result[token] = index
            }
        }

        return result
    }

    fun encode(text: String): BgeInput {
        val basicTokens = basicTokenize(text)
        val wordPieceTokens = mutableListOf<String>()

        for (token in basicTokens) {
            wordPieceTokens.addAll(wordPieceTokenize(token))
        }

        val tokens = mutableListOf<String>()
        tokens.add(clsToken)

        val availableLength = (maxLength - 2).coerceAtLeast(0)
        tokens.addAll(wordPieceTokens.take(availableLength))
        tokens.add(sepToken)

        val inputIds = LongArray(maxLength)
        val attentionMask = LongArray(maxLength)
        val tokenTypeIds = LongArray(maxLength)

        for (i in tokens.indices) {
            inputIds[i] = (vocabulary[tokens[i]] ?: unkTokenId).toLong()
            attentionMask[i] = 1L
            tokenTypeIds[i] = 0L
        }

        for (i in tokens.size until maxLength) {
            inputIds[i] = padTokenId.toLong()
            attentionMask[i] = 0L
            tokenTypeIds[i] = 0L
        }

        return BgeInput(
            inputIds = inputIds,
            attentionMask = attentionMask,
            tokenTypeIds = tokenTypeIds,
            tokens = tokens
        )
    }

    private fun basicTokenize(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            if (current.isNotEmpty()) {
                val normalized = Normalizer.normalize(
                    current.toString().lowercase(Locale.ROOT),
                    Normalizer.Form.NFD
                )

                val cleaned = buildString {
                    for (char in normalized) {
                        if (
                            Character.getType(char) !=
                            Character.NON_SPACING_MARK.toInt()
                        ) {
                            append(char)
                        }
                    }
                }

                if (cleaned.isNotEmpty()) {
                    result.add(cleaned)
                }

                current.clear()
            }
        }

        for (char in text) {
            when {
                isControl(char) -> {
                    flush()
                }

                isWhitespace(char) -> {
                    flush()
                }

                isChinese(char) -> {
                    flush()
                    result.add(char.toString())
                }

                isPunctuation(char) -> {
                    flush()
                    result.add(char.toString())
                }

                else -> {
                    current.append(char)
                }
            }
        }

        flush()

        return result
    }

    private fun wordPieceTokenize(token: String): List<String> {
        if (token.isEmpty()) {
            return emptyList()
        }

        if (token.length > 100) {
            return listOf(unkToken)
        }

        val output = mutableListOf<String>()
        var start = 0

        while (start < token.length) {
            var end = token.length
            var currentMatch: String? = null

            while (start < end) {
                var subToken = token.substring(start, end)

                if (start > 0) {
                    subToken = "##$subToken"
                }

                if (vocabulary.containsKey(subToken)) {
                    currentMatch = subToken
                    break
                }

                end--
            }

            if (currentMatch == null) {
                return listOf(unkToken)
            }

            output.add(currentMatch)
            start = end
        }

        return output
    }

    private fun isWhitespace(char: Char): Boolean {
        return char == ' ' ||
                char == '\t' ||
                char == '\n' ||
                char == '\r' ||
                Character.getType(char) ==
                Character.SPACE_SEPARATOR.toInt()
    }

    private fun isControl(char: Char): Boolean {
        if (char == '\t' || char == '\n' || char == '\r') {
            return false
        }

        val type = Character.getType(char)

        return type == Character.CONTROL.toInt() ||
                type == Character.FORMAT.toInt()
    }

    private fun isPunctuation(char: Char): Boolean {
        val type = Character.getType(char)

        return type == Character.CONNECTOR_PUNCTUATION.toInt() ||
                type == Character.DASH_PUNCTUATION.toInt() ||
                type == Character.START_PUNCTUATION.toInt() ||
                type == Character.END_PUNCTUATION.toInt() ||
                type == Character.INITIAL_QUOTE_PUNCTUATION.toInt() ||
                type == Character.FINAL_QUOTE_PUNCTUATION.toInt() ||
                type == Character.OTHER_PUNCTUATION.toInt() ||
                char in "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
    }

    private fun isChinese(char: Char): Boolean {
        val code = char.code

        return code in 0x4E00..0x9FFF ||
                code in 0x3400..0x4DBF ||
                code in 0x20000..0x2A6DF ||
                code in 0x2A700..0x2B73F ||
                code in 0x2B740..0x2B81F ||
                code in 0x2B820..0x2CEAF ||
                code in 0xF900..0xFAFF ||
                code in 0x2F800..0x2FA1F
    }
}
