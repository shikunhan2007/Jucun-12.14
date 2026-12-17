package com.jucun.core.scanner

internal typealias CategoryKey = Pair<String,String>
internal fun CategoryKey.caption() = if (second.isBlank()) first else "$first / $second"

internal fun frequentLabels(history: List<Habit>, valid: Set<CategoryKey>): List<CategoryKey> =
    history.distinctBy { it.id }.map { it.label }.filter { it in valid }
        .groupingBy { it }.eachCount().entries.filter { it.value >= 2 }
        .sortedByDescending { it.value }.take(3).map { it.key }

internal data class BodyMatch(val label: CategoryKey, val count: Int)

internal fun cosine(a: FloatArray, b: FloatArray): Double? {
    // Chinese and English BGE embeddings belong to different vector spaces.
    if (a.isEmpty() || a.size != b.size) return null
    var aa = 0.0
    var bb = 0.0
    var ab = 0.0
    for (i in a.indices) {
        val x = a[i].toDouble()
        val y = b[i].toDouble()
        aa += x*x
        bb += y*y
        ab += x*y
    }
    return (ab / kotlin.math.sqrt(aa*bb)).takeIf { it.isFinite() }
}

internal fun bodyMatch(query: FloatArray, samples: List<Habit>, valid: Set<CategoryKey>): BodyMatch? {
    val scored = samples.distinctBy { it.id }.filter { it.label in valid }.mapNotNull { sample ->
        val score = cosine(query, sample.vector ?: return@mapNotNull null) ?: return@mapNotNull null
        sample.label to score
    }.sortedByDescending { it.second }
    val winner = scored.firstOrNull()?.first ?: return null
    val support = scored.filter { it.first == winner && it.second >= 0.80 }
    if (support.size < 2) return null
    val rival = scored.firstOrNull { it.first != winner }
    if (rival != null && support[1].second - rival.second < 0.05) return null
    return BodyMatch(winner,support.size)
}

internal fun belongsToFolder(label: CategoryKey, chosen: CategoryKey, bound: Set<CategoryKey>): Boolean =
    label == chosen || (chosen.second.isEmpty() && label.first == chosen.first && label !in bound)
