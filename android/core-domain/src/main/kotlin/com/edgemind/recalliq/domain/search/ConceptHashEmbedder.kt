package com.edgemind.recalliq.domain.search

import com.edgemind.recalliq.domain.port.Embedder
import com.edgemind.recalliq.domain.text.Terms
import kotlin.math.sqrt

/**
 * Built-in, model-free embedder: feature-hashed words, concepts and character trigrams.
 * Ships inside the APK so search works on first launch. EmbeddingGemma replaces it once
 * the model file is imported. Ported from prototype-web/web/js/index/hashEmbedder.js.
 */
class ConceptHashEmbedder : Embedder {
    override val dims = 256
    override val name = "Built-in concept vectors"

    override suspend fun embed(text: String): FloatArray = embedNow(text)

    fun embedNow(text: String): FloatArray {
        val v = FloatArray(dims)
        fun add(feature: String, weight: Float) {
            val h = fnv1a(feature)
            val slot = (h.toUInt() % dims.toUInt()).toInt()
            v[slot] += if (h and 0x10000 != 0) weight else -weight
        }
        for (t in Terms.terms(text)) {
            add(t, 1f)
            if (!t.startsWith('#')) for (i in 0..t.length - 3) add("~" + t.substring(i, i + 3), 0.25f)
        }
        return VectorMath.normalize(v)
    }

    private fun fnv1a(s: String): Int {
        var h = 0x811C9DC5.toInt()
        for (c in s) h = (h xor c.code) * 16777619
        return h
    }
}

object VectorMath {
    fun normalize(v: FloatArray): FloatArray {
        var sum = 0.0
        for (x in v) sum += x * x
        val norm = sqrt(sum).toFloat().takeIf { it > 0f } ?: 1f
        return FloatArray(v.size) { v[it] / norm }
    }

    fun dot(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size) return 0f
        var s = 0f
        for (i in a.indices) s += a[i] * b[i]
        return s
    }

    /** Quantise a unit vector to int8 for storage: 4x smaller, cosine error well under 1%. */
    fun toInt8(v: FloatArray): ByteArray = ByteArray(v.size) { (v[it] * 127f).toInt().coerceIn(-127, 127).toByte() }

    fun fromInt8(b: ByteArray): FloatArray = FloatArray(b.size) { b[it] / 127f }
}
