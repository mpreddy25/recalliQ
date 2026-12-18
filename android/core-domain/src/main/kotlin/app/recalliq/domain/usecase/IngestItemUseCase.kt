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
        if (raw.source == SourceKind.SMS && PrivacyFilter.isOtp(read.text)) return Result.Skipped("one-time password")
        if (!READABLE.containsMatchIn(read.text)) return Result.Skipped("no readable text")
        val item = analysed(MemoryItem(raw.id, raw.source, raw.savedAt, ItemKind.NOTE, "", PrivacyFilter.mask(read.text), words = read.words, sourceUri = raw.uri))
        repository.upsert(item)
        return Result.Indexed(item)
    }

    /** Reads facts again from the stored text after the rules change. No OCR, so it is quick. */
    suspend fun refreshFacts(isStopped: () -> Boolean = { false }) {
        for (id in repository.ids()) {
            if (isStopped()) return
            repository.get(id)?.let { repository.upsert(analysed(it)) }
        }
    }

    private suspend fun analysed(item: MemoryItem): MemoryItem {
        val extraction = extractor.extract(item.text)
        val vector = embedder.embed("${extraction.title} ${extraction.kind.name.lowercase()} ${item.text}")
        return item.copy(kind = extraction.kind, title = extraction.title, facts = extraction.facts, vector = vector)
    }

    private companion object {
        val READABLE = Regex("[A-Za-z0-9]{3}")
    }
}
