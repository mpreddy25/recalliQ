package app.recalliq.domain

import app.recalliq.domain.extract.RuleBasedFactExtractor
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.search.ConceptHashEmbedder
import app.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class InMemoryRepository : MemoryRepository {
    val items = MutableStateFlow<List<MemoryItem>>(emptyList())
    override suspend fun upsert(item: MemoryItem) { items.value = items.value.filter { it.id != item.id } + item }
    override suspend fun get(id: String) = items.value.firstOrNull { it.id == id }
    override suspend fun candidates(query: String) = items.value
    override fun observeAll(): Flow<List<MemoryItem>> = items
    override fun observeCount(): Flow<Int> = items.map { it.size }
    override suspend fun delete(id: String) { items.value = items.value.filter { it.id != id } }
    override suspend fun count() = items.value.size
    override suspend fun ids() = items.value.map { it.id }
    override suspend fun ofKind(kind: app.recalliq.domain.model.ItemKind, limit: Int) =
        items.value.filter { it.kind == kind }.sortedByDescending { it.savedAt }.take(limit)
}

val embedder = ConceptHashEmbedder()

suspend fun seededRepository(): Pair<InMemoryRepository, IngestItemUseCase> {
    val repo = InMemoryRepository()
    val ingest = IngestItemUseCase(repo, embedder, RuleBasedFactExtractor())
    for (s in SEED) ingest(RawItem(s.id, s.source, "asset://samples/${s.id}.jpg", "image/jpeg", s.savedAt), OcrResult(s.text, emptyList()))
    return repo to ingest
}
