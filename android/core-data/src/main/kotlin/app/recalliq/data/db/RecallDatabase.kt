package app.recalliq.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

/** One indexed item. Facts and word boxes are small JSON blobs; the vector is int8. */
@Entity(tableName = "memory", indices = [Index("savedAt"), Index("kind")])
data class MemoryEntity(
    @PrimaryKey val id: String,
    val source: String,
    val savedAt: String,
    val kind: String,
    val title: String,
    val text: String,
    val factsJson: String,
    val wordsJson: String,
    val sourceUri: String?,
    val vector: ByteArray,
    val updatedAt: Long,
) {
    override fun equals(other: Any?) = other is MemoryEntity && other.id == id && other.updatedAt == updatedAt
    override fun hashCode() = id.hashCode()
}

/** A shared-storage file that has been read, whether or not it held text worth indexing. */
@Entity(tableName = "scanned_file")
data class ScannedFile(@PrimaryKey val uri: String, val itemId: String, val indexed: Boolean)

data class ScannedCounts(val checked: Int, val withText: Int)

@Dao
interface ScannedFileDao {
    @Upsert suspend fun upsert(file: ScannedFile)
    @Query("SELECT * FROM scanned_file") suspend fun all(): List<ScannedFile>
    @Query("DELETE FROM scanned_file WHERE uri = :uri") suspend fun delete(uri: String)
    @Query("SELECT COUNT(*) AS checked, COALESCE(SUM(indexed), 0) AS withText FROM scanned_file")
    fun observeCounts(): Flow<ScannedCounts>
}

/** Columns a search needs. Word boxes are left out: they are big and only the item screen draws them. */
internal const val SEARCH_COLUMNS =
    "memory.id, memory.source, memory.savedAt, memory.kind, memory.title, memory.text, memory.factsJson, " +
        "'[]' AS wordsJson, memory.sourceUri, memory.vector, memory.updatedAt"

@Dao
interface MemoryDao {
    @Upsert suspend fun upsert(entity: MemoryEntity)
    @Upsert suspend fun upsertAll(entities: List<MemoryEntity>)
    @Query("SELECT * FROM memory WHERE id = :id") suspend fun get(id: String): MemoryEntity?
    @Query(
        "SELECT id, source, savedAt, kind, title, '' AS text, factsJson, '[]' AS wordsJson, sourceUri, x'' AS vector, updatedAt " +
            "FROM memory ORDER BY savedAt DESC",
    )
    fun observeAll(): Flow<List<MemoryEntity>>
    @Query("SELECT COUNT(*) FROM memory") fun observeCount(): Flow<Int>
    @Query("SELECT $SEARCH_COLUMNS FROM memory") suspend fun all(): List<MemoryEntity>
    @Query("SELECT $SEARCH_COLUMNS FROM memory ORDER BY savedAt DESC LIMIT :limit") suspend fun recent(limit: Int): List<MemoryEntity>
    @Query("DELETE FROM memory WHERE id = :id") suspend fun delete(id: String)
    @Query("SELECT COUNT(*) FROM memory") suspend fun count(): Int
    @Query("SELECT id FROM memory") suspend fun ids(): List<String>
    @Query("SELECT $SEARCH_COLUMNS FROM memory WHERE kind = :kind ORDER BY savedAt DESC LIMIT :limit")
    suspend fun ofKind(kind: String, limit: Int): List<MemoryEntity>
    @RawQuery suspend fun raw(query: SupportSQLiteQuery): List<MemoryEntity>
}

@Database(entities = [MemoryEntity::class, ScannedFile::class], version = 2, exportSchema = false)
abstract class RecallDatabase : RoomDatabase() {
    abstract fun memoryDao(): MemoryDao
    abstract fun scannedFileDao(): ScannedFileDao

    object AddScannedFiles : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) = db.execSQL(
            "CREATE TABLE IF NOT EXISTS `scanned_file` (`uri` TEXT NOT NULL, `itemId` TEXT NOT NULL, `indexed` INTEGER NOT NULL, PRIMARY KEY(`uri`))",
        )
    }

    /**
     * Full-text index (FTS5, BM25) kept in sync by triggers. Room does not model FTS5 tables,
     * so they are created here and queried with @RawQuery.
     */
    object FtsCallback : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            runCatching {
                db.execSQL(
                    "CREATE VIRTUAL TABLE IF NOT EXISTS memory_fts USING fts5(" +
                        "title, text, content='memory', content_rowid='rowid', tokenize='unicode61 remove_diacritics 2')",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS memory_ai AFTER INSERT ON memory BEGIN " +
                        "INSERT INTO memory_fts(rowid, title, text) VALUES (new.rowid, new.title, new.text); END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS memory_ad AFTER DELETE ON memory BEGIN " +
                        "INSERT INTO memory_fts(memory_fts, rowid, title, text) VALUES ('delete', old.rowid, old.title, old.text); END",
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS memory_au AFTER UPDATE ON memory BEGIN " +
                        "INSERT INTO memory_fts(memory_fts, rowid, title, text) VALUES ('delete', old.rowid, old.title, old.text); " +
                        "INSERT INTO memory_fts(rowid, title, text) VALUES (new.rowid, new.title, new.text); END",
                )
            }
        }
    }
}
