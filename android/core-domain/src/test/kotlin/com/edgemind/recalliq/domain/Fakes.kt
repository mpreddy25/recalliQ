package com.edgemind.recalliq.domain

import com.edgemind.recalliq.domain.extract.RuleBasedFactExtractor
import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.port.MemoryRepository
import com.edgemind.recalliq.domain.port.OcrResult
import com.edgemind.recalliq.domain.port.RawItem
import com.edgemind.recalliq.domain.search.ConceptHashEmbedder
import com.edgemind.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

class InMemoryRepository : MemoryRepository {
    val items = MutableStateFlow<List<MemoryItem>>(emptyList())
    override suspend fun upsert(item: MemoryItem) { items.value = items.value.filter { it.id != item.id } + item }
    override suspend fun get(id: String) = items.value.firstOrNull { it.id == id }
    override suspend fun candidates(query: String) = items.value
    override fun observeAll(): Flow<List<MemoryItem>> = items
    override suspend fun delete(id: String) { items.value = items.value.filter { it.id != id } }
    override suspend fun count() = items.value.size
}

val embedder = ConceptHashEmbedder()

suspend fun seededRepository(): Pair<InMemoryRepository, IngestItemUseCase> {
    val repo = InMemoryRepository()
    val ingest = IngestItemUseCase(repo, embedder, RuleBasedFactExtractor())
    for (s in SEED) ingest(RawItem(s.id, s.source, "asset://samples/${s.id}.jpg", "image/jpeg", s.savedAt), OcrResult(s.text, emptyList()))
    return repo to ingest
}
