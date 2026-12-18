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
import app.recalliq.domain.extract.RuleBasedFactExtractor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicBoolean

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
        /** Files read so far, and how many of them held text. */
        val checked: Int = 0,
        val withText: Int = 0,
        val pending: Int = 0,
        val lastRunMillis: Long = 0,
    )

    enum class Outcome { DONE, NO_ACCESS, TOO_HOT, STORAGE_NOT_READY }

    private val prefs = context.getSharedPreferences("file_index", Context.MODE_PRIVATE)
    private val power = context.getSystemService(PowerManager::class.java)
    private val mutex = Mutex()
    private val relist = AtomicBoolean(false)
    private val progress = MutableStateFlow(
        Status(enabled = prefs.getBoolean(ENABLED, false), pending = prefs.getInt(PENDING, 0), lastRunMillis = prefs.getLong(LAST_RUN, 0)),
    )
    val status: Flow<Status> = combine(progress, scanned.observeCounts().conflate()) { p, n -> p.copy(checked = n.checked, withText = n.withText) }

    val isEnabled: Boolean get() = progress.value.enabled

    fun hasAccess() = connector.hasAccess()

    fun setEnabled(on: Boolean) {
        prefs.edit().putBoolean(ENABLED, on).apply()
        progress.update { it.copy(enabled = on) }
    }

    /** [onProgress] gets (files done, files to do in this run) before each batch. */
    suspend fun run(onProgress: suspend (done: Int, total: Int) -> Unit = { _, _ -> }): Outcome {
        if (!hasAccess()) return Outcome.NO_ACCESS
        if (!mutex.tryLock()) {
            relist.set(true) // The run in progress looks for new files before its next batch.
            return Outcome.DONE
        }
        progress.update { it.copy(running = true) }
        var pending = progress.value.pending
        var read = 0
        var withText = 0
        try {
            if (prefs.getInt(FACTS_VERSION, 1) < RuleBasedFactExtractor.VERSION) {
                Log.i(TAG, "refreshing facts")
                val job = currentCoroutineContext()
                // Resumes where it stopped if Android cancels the work, so it finishes even in short runs.
                val from = if (prefs.getInt(FACTS_RUN_VERSION, 0) == RuleBasedFactExtractor.VERSION) prefs.getInt(FACTS_DONE, 0) else 0
                prefs.edit().putInt(FACTS_RUN_VERSION, RuleBasedFactExtractor.VERSION).apply()
                val finished = ingest.refreshFacts(from, { prefs.edit().putInt(FACTS_DONE, it).apply() }) { !job.isActive }
                if (!finished) return Outcome.DONE.also { Log.i(TAG, "fact refresh paused") }
                prefs.edit().putInt(FACTS_VERSION, RuleBasedFactExtractor.VERSION).putInt(FACTS_DONE, 0).apply()
                Log.i(TAG, "fact refresh done")
            }
            passes@ while (true) {
                relist.set(false)
                val files = connector.newItems(0).toList()
                // Right after a restart Android can report shared storage as empty. That is not "nothing left to do".
                if (files.isEmpty()) return Outcome.STORAGE_NOT_READY
                val todo = reconcile(files)
                pending = todo.size
                progress.update { it.copy(pending = pending) }
                Log.i(TAG, "listed=${files.size} pending=$pending") // Counts only: never log names or contents.
                val waiting = todo.groupingBy { SharedStorageConnector.folderLabel(it.uri) }.eachCount()
                files.groupingBy { SharedStorageConnector.folderLabel(it.uri) }.eachCount().forEach { (folder, n) ->
                    Log.i(TAG, "folder=$folder listed=$n pending=${waiting[folder] ?: 0}")
                }
                // Newest first, so relisting puts a file saved during a long run at the front.
                if (todo.isEmpty()) return Outcome.DONE
                for (batch in todo.chunked(BATCH)) {
                    if (relist.get()) continue@passes
                    if (power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) return Outcome.TOO_HOT
                    // Saved as we go: if the app is killed, the next start shows the true number.
                    prefs.edit().putInt(PENDING, pending).apply()
                    onProgress(todo.size - pending, todo.size)
                    for (group in batch.chunked(PARALLEL)) {
                        coroutineScope {
                            group.map { raw -> async { index(raw).also { scanned.upsert(ScannedFile(raw.uri, raw.id, indexed = it)) } } }
                                .awaitAll().forEach { read++; if (it) withText++ }
                        }
                        pending -= group.size
                        progress.update { it.copy(pending = pending) }
                    }
                }
            }
        } finally {
            val now = System.currentTimeMillis()
            prefs.edit().putInt(PENDING, pending).putLong(LAST_RUN, now).apply()
            progress.update { it.copy(running = false, lastRunMillis = now) }
            mutex.unlock()
            Log.i(TAG, "run ended, pending=$pending, read with text=$withText of $read")
        }
    }

    /** Drops items whose file was deleted or edited, and returns the files still to read. */
    private suspend fun reconcile(files: List<RawItem>): List<RawItem> {
        val known = scanned.all()
        val current = files.associate { it.uri to it.id }
        for (old in known) {
            if (current[old.uri] == old.itemId) continue
            // Missing from the list but still on the phone: the listing was incomplete, so keep the item.
            if (old.uri !in current && connector.exists(old.uri)) continue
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
        const val BATCH = 48
        /** Files read at once: faster on a big library, without taking every core. */
        const val PARALLEL = 3
        const val ENABLED = "enabled"
        const val PENDING = "pending"
        const val LAST_RUN = "lastRun"
        const val FACTS_VERSION = "factsVersion"
        const val FACTS_RUN_VERSION = "factsRunVersion"
        const val FACTS_DONE = "factsDone"
    }
}
