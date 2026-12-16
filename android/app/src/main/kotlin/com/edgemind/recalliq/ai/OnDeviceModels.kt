package com.edgemind.recalliq.ai

import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.port.AnswerEngine
import com.edgemind.recalliq.domain.port.LlmBackend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Slot for the on-device language model (LiteRT-LM, GPU then CPU in Round 2; NPU at the finale).
 * Until a .litertlm file is imported, the app answers from the fast path and says so on the
 * Privacy & Benchmark screen. Replaced by LiteRtLmAnswerEngine on Day 4 (Dec 19).
 */
class NoModelAnswerEngine : AnswerEngine {
    override val isAvailable = false
    override val backend: LlmBackend? = null
    override fun answer(question: String, context: List<MemoryItem>): Flow<String> = emptyFlow()
    override suspend fun unload() = Unit
}
