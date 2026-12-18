package app.recalliq.data.repository

import androidx.sqlite.db.SimpleSQLiteQuery
import app.recalliq.data.db.MemoryDao
import app.recalliq.data.db.MemoryEntity
import app.recalliq.data.db.SEARCH_COLUMNS
import app.recalliq.domain.model.Fact
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.model.WordBox
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.search.VectorMath
import app.recalliq.domain.text.Terms
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

class RoomMemoryRepository(private val dao: MemoryDao) : MemoryRepository {

    override suspend fun upsert(item: MemoryItem) = dao.upsert(item.toEntity())
    override suspend fun upsertAll(items: List<MemoryItem>) = dao.upsertAll(items.map { it.toEntity() })
    override suspend fun get(id: String) = dao.get(id)?.toDomain()
    override fun observeAll(): Flow<List<MemoryItem>> = dao.observeAll()
        .conflate() // Indexing adds items faster than a screen needs to redraw.
        .map { list -> list.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)
    override fun observeCount(): Flow<Int> = dao.observeCount()
    override suspend fun delete(id: String) = dao.delete(id)
    override suspend fun count() = dao.count()
    override suspend fun ids() = dao.ids()
    override suspend fun ofKind(kind: ItemKind, limit: Int) = dao.ofKind(kind.name, limit).map { it.toDomain() }

    /**
     * Small libraries are scanned whole: the ranker's typo and concept matching beats a
     * keyword prefilter, and int8 cosine over a few thousand items takes milliseconds.
     * Larger libraries are prefiltered with FTS5 (BM25) plus the most recent items.
     */
    override suspend fun candidates(query: String): List<MemoryItem> {
        if (dao.count() <= FULL_SCAN_LIMIT) return dao.all().map { it.toDomain() }
        // Synonyms and a shorter prefix, so "aadhar" still finds "Aadhaar" and "cost" finds "amount".
        val words = Terms.words(query).distinct().take(8).flatMap(Terms::variants)
            .map { it.replace("\"", "").let { w -> if (w.length > 5) w.dropLast(2) else w } }.distinct()
        val fts = if (words.isEmpty()) emptyList() else runCatching {
            val match = words.joinToString(" OR ") { "\"$it\"*" }
            dao.raw(
                SimpleSQLiteQuery(
                    "SELECT $SEARCH_COLUMNS FROM memory JOIN memory_fts ON memory.rowid = memory_fts.rowid " +
                        "WHERE memory_fts MATCH ? ORDER BY bm25(memory_fts) LIMIT $FTS_LIMIT",
                    arrayOf(match),
                ),
            )
        }.getOrDefault(emptyList())
        return (fts + dao.recent(RECENT_LIMIT)).distinctBy { it.id }.map { it.toDomain() }
    }

    private companion object {
        const val FULL_SCAN_LIMIT = 5_000
        const val FTS_LIMIT = 1_000
        const val RECENT_LIMIT = 200
    }
}

internal fun MemoryItem.toEntity() = MemoryEntity(
    id = id,
    source = source.name,
    savedAt = savedAt,
    kind = kind.name,
    title = title,
    text = text,
    factsJson = JSONArray(facts.map { JSONObject().put("key", it.key).put("label", it.label).put("value", it.value).putOpt("holder", it.holder) }).toString(),
    wordsJson = JSONArray(words.map { JSONObject().put("t", it.text).put("x", it.x).put("y", it.y).put("w", it.w).put("h", it.h) }).toString(),
    sourceUri = sourceUri,
    vector = VectorMath.toInt8(vector),
    updatedAt = System.currentTimeMillis(),
)

internal fun MemoryEntity.toDomain(): MemoryItem {
    val facts = JSONArray(factsJson).let { a ->
        List(a.length()) { a.getJSONObject(it).let { o -> Fact(o.getString("key"), o.getString("label"), o.getString("value"), o.optString("holder").ifEmpty { null }) } }
    }
    val words = JSONArray(wordsJson).let { a ->
        List(a.length()) { a.getJSONObject(it).let { o -> WordBox(o.getString("t"), o.getInt("x"), o.getInt("y"), o.getInt("w"), o.getInt("h")) } }
    }
    return MemoryItem(
        id = id,
        source = runCatching { SourceKind.valueOf(source) }.getOrDefault(SourceKind.SHARED),
        savedAt = savedAt,
        kind = runCatching { ItemKind.valueOf(kind) }.getOrDefault(ItemKind.NOTE),
        title = title,
        text = text,
        facts = facts,
        words = words,
        sourceUri = sourceUri,
        vector = VectorMath.fromInt8(vector),
    )
}
