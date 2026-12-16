package com.edgemind.recalliq.domain.port

import com.edgemind.recalliq.domain.model.Fact
import com.edgemind.recalliq.domain.model.ItemKind
import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.model.SourceKind
import com.edgemind.recalliq.domain.model.WordBox
import kotlinx.coroutines.flow.Flow

// The domain owns these interfaces. :core-data and :app implement them.

data class OcrResult(val text: String, val words: List<WordBox>, val confidence: Float? = null)

/** Reads text from an image. Implemented by ML Kit in :core-data. */
interface OcrEngine {
    suspend fun recognize(imageUri: String): OcrResult
}

/** An item a connector found, before any text is read from it. */
data class RawItem(
    val id: String,
    val source: SourceKind,
    val uri: String,
    val mimeType: String,
    val savedAt: String,
    /** Already-known text, e.g. an SMS body. Null when it must be read from [uri]. */
    val text: String? = null,
)

/** Turns a document (PDF, and later Office files) into text. */
interface DocumentParser {
    fun supports(mimeType: String): Boolean
    suspend fun parse(item: RawItem): OcrResult
}

/** One source of items: MediaStore, SMS, shared files. */
interface SourceConnector {
    val source: SourceKind
    /** Items added since [sinceMillis]. Must be cheap to call and safe to re-run. */
    fun newItems(sinceMillis: Long): Flow<RawItem>
}

/** Turns text into a normalised vector. Built-in hash embedder now, EmbeddingGemma once imported. */
interface Embedder {
    val dims: Int
    val name: String
    suspend fun embed(text: String): FloatArray
}

data class Extraction(val kind: ItemKind, val title: String, val facts: List<Fact>)

interface FactExtractor {
    fun extract(text: String): Extraction
}

/** Encrypted local store of items and their vectors. */
interface MemoryRepository {
    suspend fun upsert(item: MemoryItem)
    suspend fun get(id: String): MemoryItem?
    /** Candidate items for a query. May prefilter with full-text search; the ranker decides the order. */
    suspend fun candidates(query: String): List<MemoryItem>
    fun observeAll(): Flow<List<MemoryItem>>
    suspend fun delete(id: String)
    suspend fun count(): Int
}

/** Backend the language model runs on, tried in this order. NPU is a finale slot. */
enum class LlmBackend { NPU, GPU, CPU }

/** On-device language model (LiteRT-LM). Optional: the app works without it. */
interface AnswerEngine {
    /** True once a model file has been imported and can be loaded. */
    val isAvailable: Boolean
    val backend: LlmBackend?
    fun answer(question: String, context: List<MemoryItem>): Flow<String>
    /** Free the model's memory. Called after the idle timeout. */
    suspend fun unload()
}
