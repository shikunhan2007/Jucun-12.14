package com.jucun.core.classification

import java.util.Locale

internal object DocumentKeywords {
    private val vocabulary by lazy {
        CategoryKnowledgeBase.knowledge
            .flatMap { it.coreKeywords + it.auxiliaryKeywords }
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.length >= 2 }
            .distinct()
    }

    fun extract(text: String): List<String> {
        val body = text.lowercase(Locale.ROOT)
        return vocabulary.mapNotNull { term ->
            val first = body.indexOf(term)
            if (first < 0) return@mapNotNull null
            var hits = 1
            var offset = first + term.length
            while (hits < 5) {
                val next = body.indexOf(term, offset)
                if (next < 0) break
                hits++
                offset = next + term.length
            }
            Hit(term, hits, first)
        }.sortedWith(
            compareByDescending<Hit> { it.count }
                .thenByDescending { it.term.length }
                .thenBy { it.first }
        ).take(12).map { it.term }
    }

    private data class Hit(val term: String, val count: Int, val first: Int)
}
