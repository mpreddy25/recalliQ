package app.recalliq.domain.usecase

import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.Embedder
import app.recalliq.domain.port.FactExtractor
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.privacy.PrivacyFilter

/** Text in, searchable memory out: privacy filter, fact extraction, embedding, encrypted store. */
class IngestItemUseCase(
    private val repository: MemoryRepository,
    private val embedder: Embedder,
    private val extractor: FactExtractor,
) {
    sealed interface Result {
        data class Indexed(val item: MemoryItem) : Result
        data class Skipped(val reason: String) : Result
    }

    suspend operator fun invoke(raw: RawItem, read: OcrResult): Result {
        if ((raw.source == SourceKind.SMS || raw.source == SourceKind.CHAT) && PrivacyFilter.isOtp(read.text)) return Result.Skipped("one-time password")
        if (!READABLE.containsMatchIn(read.text)) return Result.Skipped("no readable text")
        val text = PrivacyFilter.mask(read.text)
        val item = analysed(MemoryItem(raw.id, raw.source, raw.savedAt, ItemKind.NOTE, "", text, words = PrivacyFilter.maskWords(read.words, text), sourceUri = raw.uri))
        repository.upsert(item)
        return Result.Indexed(item)
    }

    /** Reads facts again from the stored text after the rules change. No OCR, so it is quick. */
    /**
     * Resumable: items are read in id order from [from], and [onProgress] gets the position to resume at
     * every [REFRESH_STEP] items. Returns true once every item is done, false if stopped first.
     */
    suspend fun refreshFacts(from: Int = 0, onProgress: (Int) -> Unit = {}, isStopped: () -> Boolean = { false }): Boolean {
        val ids = repository.ids().sorted()
        for (start in from until ids.size step REFRESH_STEP) {
            if (isStopped()) return false
            val end = minOf(start + REFRESH_STEP, ids.size)
            // Masked again too, so items stored under older privacy rules lose what the new rules hide.
            repository.upsertAll(ids.subList(start, end).mapNotNull { repository.get(it) }.map { item ->
                val text = PrivacyFilter.remask(item.text)
                analysed(item.copy(text = text, words = PrivacyFilter.maskWords(item.words, text)))
            })
            onProgress(end)
        }
        return true
    }

    private suspend fun analysed(item: MemoryItem): MemoryItem {
        val extraction = extractor.extract(item.text)
        // The vector only depends on title, kind and text: keep it when a refresh leaves those unchanged.
        val same = item.vector.isNotEmpty() && item.title == extraction.title && item.kind == extraction.kind
        val vector = if (same) item.vector else embedder.embed("${extraction.title} ${extraction.kind.name.lowercase()} ${item.text}")
        return item.copy(kind = extraction.kind, title = extraction.title, facts = extraction.facts, vector = vector)
    }

    private companion object {
        val READABLE = Regex("[A-Za-z0-9]{3}")
        const val REFRESH_STEP = 200
    }
}
