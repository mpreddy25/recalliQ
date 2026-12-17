package app.recalliq.domain.usecase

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
        val text = PrivacyFilter.mask(read.text)
        val extraction = extractor.extract(text)
        val vector = embedder.embed("${extraction.title} ${extraction.kind.name.lowercase()} $text")
        val item = MemoryItem(
            id = raw.id,
            source = raw.source,
            savedAt = raw.savedAt,
            kind = extraction.kind,
            title = extraction.title,
            text = text,
            facts = extraction.facts,
            words = read.words,
            sourceUri = raw.uri,
            vector = vector,
        )
        repository.upsert(item)
        return Result.Indexed(item)
    }

    private companion object {
        val READABLE = Regex("[A-Za-z0-9]{3}")
    }
}
