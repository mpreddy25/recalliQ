package com.edgemind.recalliq.domain.usecase

import com.edgemind.recalliq.domain.answer.FastPathAnswerer
import com.edgemind.recalliq.domain.model.Answer
import com.edgemind.recalliq.domain.model.AnswerEngineKind
import com.edgemind.recalliq.domain.model.AskResult
import com.edgemind.recalliq.domain.port.AnswerEngine
import com.edgemind.recalliq.domain.port.Embedder
import com.edgemind.recalliq.domain.port.LlmBackend
import com.edgemind.recalliq.domain.port.MemoryRepository
import com.edgemind.recalliq.domain.search.HybridRanker
import kotlinx.coroutines.flow.fold

/**
 * Fast path first, language model only when needed:
 * 1. Rank candidates (full-text + vectors). Below the coverage threshold -> "not found", no guessing.
 * 2. If a stored fact answers the question directly, return it (no model loaded, ~ms).
 * 3. Otherwise, if a model has been imported, let it answer from the top hits only, with citations.
 */
class AskQuestionUseCase(
    private val repository: MemoryRepository,
    private val embedder: Embedder,
    private val ranker: HybridRanker = HybridRanker(),
    private val fastPath: FastPathAnswerer = FastPathAnswerer(),
    private val slm: AnswerEngine? = null,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    suspend operator fun invoke(question: String): AskResult {
        val started = nowMs()
        val hits = ranker.rank(repository.candidates(question), embedder.embed(question), question, limit = 5)
        val fast = fastPath.answer(question, hits)
        val needsModel = fast is Answer.Exact && !fast.direct
        if (!needsModel || slm == null || !slm.isAvailable) {
            return AskResult(fast, hits, nowMs() - started, AnswerEngineKind.FAST_PATH)
        }
        val context = hits.take(MAX_CONTEXT_ITEMS).map { it.item }
        val text = slm.answer(question, context).fold(StringBuilder()) { sb, token -> sb.append(token) }.toString().trim()
        val answer = if (text.isEmpty()) fast else Answer.Generated(text, context)
        val engine = when (slm.backend) {
            LlmBackend.NPU -> AnswerEngineKind.SLM_NPU
            LlmBackend.GPU -> AnswerEngineKind.SLM_GPU
            else -> AnswerEngineKind.SLM_CPU
        }
        return AskResult(answer, hits, nowMs() - started, if (text.isEmpty()) AnswerEngineKind.FAST_PATH else engine)
    }

    private companion object {
        const val MAX_CONTEXT_ITEMS = 3
    }
}
