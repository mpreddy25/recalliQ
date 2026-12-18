package app.recalliq.domain.port

import app.recalliq.domain.model.Fact
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.Profile
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.model.WordBox
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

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

/** The user's own name and family, kept encrypted on the phone. */
interface ProfileStore {
    suspend fun load(): Profile
    suspend fun save(profile: Profile)
}

/** Encrypted local store of items and their vectors. */
interface MemoryRepository {
    suspend fun upsert(item: MemoryItem)
    /** One write for many items, so screens watching the library refresh once. */
    suspend fun upsertAll(items: List<MemoryItem>) = items.forEach { upsert(it) }
    /** Items of one kind, newest first. Card questions read every saved card, however short its text. */
    suspend fun ofKind(kind: ItemKind, limit: Int): List<MemoryItem> = emptyList()
    suspend fun get(id: String): MemoryItem?
    /** Candidate items for a query, without word boxes. May prefilter with full-text search; the ranker decides the order. */
    suspend fun candidates(query: String): List<MemoryItem>
    /** Every item for list screens, newest first, without its text, words or vector. Use [get] for the full item. */
    fun observeAll(): Flow<List<MemoryItem>>
    fun observeCount(): Flow<Int>
    suspend fun delete(id: String)
    suspend fun count(): Int
    suspend fun ids(): List<String>
}

/** Backend the language model runs on, tried in this order; NPU only where a build for the SoC exists. */
enum class LlmBackend { NPU, GPU, CPU }

/** On-device language model (LiteRT-LM). Optional: the app works without it. */
interface AnswerEngine {
    /** True once a model file has been imported and can be loaded. */
    val isAvailable: Boolean
    val backend: LlmBackend?
    fun answer(question: String, context: List<MemoryItem>): Flow<String>
    /** True while a model is in memory, so a quick extra question costs no load time. */
    val isLoaded: Boolean get() = false
    /** Runs a raw prompt, for short internal questions such as picking between candidates. */
    fun complete(prompt: String): Flow<String> = emptyFlow()
    /** Free the model's memory. Called after the idle timeout. */
    suspend fun unload()
}

/**
 * Whole sentences in an Indian script into English, on the phone. Language packs are downloaded only
 * when the user taps Download; translating itself needs no network.
 */
interface QueryTranslator {
    sealed interface Result {
        data class English(val text: String) : Result
        /** The sentence is in [language] (an ISO code such as "te"), whose pack is not on the phone yet. */
        data class NeedsPack(val language: String) : Result
        data object Unavailable : Result
    }
    suspend fun toEnglish(text: String): Result
}
