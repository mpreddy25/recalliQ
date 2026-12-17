package app.recalliq.data.files

import android.content.Context
import android.os.PowerManager
import android.util.Log
import app.recalliq.data.db.ScannedFile
import app.recalliq.data.db.ScannedFileDao
import app.recalliq.domain.port.DocumentParser
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex

/**
 * Keeps the index in step with the files on shared storage. Every file read is recorded, so a
 * stopped run resumes where it left off, files with old dates are not missed, and files without
 * text are not read twice.
 */
class FileIndexer(
    context: Context,
    private val connector: SharedStorageConnector,
    private val parsers: List<DocumentParser>,
    private val ingest: IngestItemUseCase,
    private val repository: MemoryRepository,
    private val scanned: ScannedFileDao,
) {
    data class Status(
        val enabled: Boolean = false,
        val running: Boolean = false,
        val indexed: Int = 0,
        val pending: Int = 0,
        val lastRunMillis: Long = 0,
    )

    enum class Outcome { DONE, NO_ACCESS, TOO_HOT }

    private val prefs = context.getSharedPreferences("file_index", Context.MODE_PRIVATE)
    private val power = context.getSystemService(PowerManager::class.java)
    private val mutex = Mutex()
    private val progress = MutableStateFlow(
        Status(enabled = prefs.getBoolean(ENABLED, false), pending = prefs.getInt(PENDING, 0), lastRunMillis = prefs.getLong(LAST_RUN, 0)),
    )
    val status: Flow<Status> = combine(progress, scanned.observeIndexedCount()) { p, n -> p.copy(indexed = n) }

    fun hasAccess() = connector.hasAccess()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(ENABLED, on).apply()
        progress.update { it.copy(enabled = on) }
    }

    suspend fun run(): Outcome {
        if (!hasAccess()) return Outcome.NO_ACCESS
        if (!mutex.tryLock()) return Outcome.DONE // The other run covers the same files.
        progress.update { it.copy(running = true) }
        var pending = progress.value.pending
        try {
            val files = connector.newItems(0).toList()
            val todo = reconcile(files)
            pending = todo.size
            progress.update { it.copy(pending = pending) }
            for (batch in todo.chunked(BATCH)) {
                if (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) return Outcome.TOO_HOT
                for (raw in batch) {
                    currentCoroutineContext().ensureActive()
                    scanned.upsert(ScannedFile(raw.uri, raw.id, indexed = index(raw)))
                    pending--
                    progress.update { it.copy(pending = pending) }
                }
            }
            return Outcome.DONE
        } finally {
            val now = System.currentTimeMillis()
            prefs.edit().putInt(PENDING, pending).putLong(LAST_RUN, now).apply()
            progress.update { it.copy(running = false, lastRunMillis = now) }
            mutex.unlock()
            Log.i(TAG, "run ended, pending=$pending") // Counts only: never log names or contents.
        }
    }

    /** Drops items whose file was deleted or edited, and returns the files still to read. */
    private suspend fun reconcile(files: List<RawItem>): List<RawItem> {
        val known = scanned.all()
        val current = files.associate { it.uri to it.id }
        // An empty listing means storage is unavailable, not that the user deleted everything.
        if (files.isNotEmpty()) for (old in known) {
            if (current[old.uri] == old.itemId) continue
            repository.delete(old.itemId)
            scanned.delete(old.uri)
        }
        val done = known.mapTo(HashSet()) { it.itemId }
        return files.filter { it.id !in done }
    }

    private suspend fun index(raw: RawItem): Boolean = try {
        val parser = parsers.first { it.supports(raw.mimeType) }
        ingest(raw, parser.parse(raw)) is IngestItemUseCase.Result.Indexed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Damaged or password-protected. Retried only if the file changes.
        Log.w(TAG, "unreadable ${raw.mimeType}: ${e.javaClass.simpleName}")
        false
    }

    private companion object {
        const val TAG = "FileIndexer"
        const val BATCH = 50
        const val ENABLED = "enabled"
        const val PENDING = "pending"
        const val LAST_RUN = "lastRun"
    }
}
