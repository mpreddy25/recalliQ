package com.edgemind.recalliq

import com.edgemind.recalliq.domain.model.AnswerEngineKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/** Keeps the latency of recent questions for the Privacy & Benchmark screen. */
@Singleton
class BenchmarkRecorder @Inject constructor() {
    data class Sample(val ms: Long, val engine: AnswerEngineKind)
    data class Stats(val count: Int = 0, val lastMs: Long? = null, val p50Ms: Long? = null, val p95Ms: Long? = null, val lastEngine: AnswerEngineKind? = null)

    private val samples = ArrayDeque<Sample>()
    private val _stats = MutableStateFlow(Stats())
    val stats: StateFlow<Stats> = _stats

    @Synchronized
    fun record(ms: Long, engine: AnswerEngineKind) {
        samples.addLast(Sample(ms, engine))
        while (samples.size > 50) samples.removeFirst()
        val sorted = samples.map { it.ms }.sorted()
        fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt()]
        _stats.update { Stats(samples.size, ms, pct(0.5), pct(0.95), engine) }
    }
}
