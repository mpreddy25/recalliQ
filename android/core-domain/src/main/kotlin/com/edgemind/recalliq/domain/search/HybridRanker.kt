package com.edgemind.recalliq.domain.search

import com.edgemind.recalliq.domain.model.Hit
import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.text.Terms
import kotlin.math.ln

/**
 * Cosine similarity plus rarity-weighted term coverage. Coverage is also what lets the app
 * say "not found" instead of guessing: a rare query word missing from an item counts heavily
 * against it. Ported from prototype-web/web/js/index/ranker.js.
 */
class HybridRanker(
    private val vectorWeight: Double = 0.35,
    private val coverageWeight: Double = 0.65,
) {
    fun rank(items: List<MemoryItem>, queryVector: FloatArray, query: String, limit: Int = 5): List<Hit> {
        val wanted = Terms.terms(query).distinct()
        if (wanted.isEmpty() || items.isEmpty()) return emptyList()
        val itemTerms = items.map { Terms.terms("${it.title} ${it.kind.name.lowercase()} ${it.text}").distinct() }
        val weights = wanted.map { w ->
            val df = itemTerms.count { ts -> ts.any { Terms.similar(w, it) } }
            ln(1.0 + (items.size + 1) / (df + 0.5))
        }
        val total = weights.sum()
        return items.mapIndexedNotNull { i, item ->
            var covered = 0.0
            wanted.forEachIndexed { k, w -> if (itemTerms[i].any { Terms.similar(w, it) }) covered += weights[k] }
            val coverage = covered / total
            if (coverage <= 0.0) return@mapIndexedNotNull null
            val cosine = VectorMath.dot(queryVector, item.vector).toDouble()
            Hit(item, coverage, vectorWeight * cosine + coverageWeight * coverage)
        }.sortedByDescending { it.score }.take(limit)
    }
}
