package app.recalliq.ai

import android.content.Context
import android.os.PowerManager
import androidx.core.content.edit
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.port.AnswerEngine
import app.recalliq.domain.port.LlmBackend
import app.recalliq.domain.usecase.BuildPrompt
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/**
 * The on-device language model, via LiteRT-LM. The only class that touches the LiteRT-LM API.
 *
 * - Loads lazily on the first question that needs it, and unloads after [idleMs] or on memory pressure.
 * - Tries the device's backend ladder (NPU -> GPU -> CPU, see [DeviceProfile.backendLadder]). A backend
 *   that fails to initialise for a model is remembered and skipped next time, so a phone without
 *   OpenCL or an NPU build pays the failed attempt once.
 * - Not available on the Lite tier, without an imported model, or while the phone is too hot;
 *   the app then answers from the fast path.
 */
class LiteRtLmAnswerEngine(
    private val context: Context,
    private val profile: DeviceProfile,
    private val models: ModelStore,
    private val idleMs: Long = 60_000,
) : AnswerEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val prefs = context.getSharedPreferences("answer_engine", Context.MODE_PRIVATE)
    private val power = context.getSystemService(PowerManager::class.java)
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var loadedPath: String? = null
    private var idleJob: Job? = null

    private val _loaded = MutableStateFlow<LlmBackend?>(null)
    /** Backend of the model currently in memory, or null when unloaded. Shown on the Privacy screen. */
    val loaded: StateFlow<LlmBackend?> = _loaded

    override val isAvailable: Boolean
        get() = profile.tier != DeviceTier.LITE && models.active.value != null && !tooHot()

    override val backend: LlmBackend?
        get() = _loaded.value ?: models.active.value?.let { file -> profile.backendLadder.firstOrNull { it.name !in failed(file) } }

    override val isLoaded: Boolean get() = _loaded.value != null

    override fun answer(question: String, context: List<MemoryItem>): Flow<String> = complete(BuildPrompt(question, context))

    override fun complete(prompt: String): Flow<String> = flow {
        mutex.withLock {
            idleJob?.cancel()
            try {
                val eng = ensureLoaded() ?: return@withLock
                eng.createConversation(CONVERSATION).use { conversation ->
                    conversation.sendMessageAsync(prompt).collect { emit(it.toString()) }
                }
            } finally {
                idleJob = scope.launch { delay(idleMs); unload() }
            }
        }
    }.flowOn(Dispatchers.Default)

    override suspend fun unload() = mutex.withLock { close() }

    /** Called from Application.onTrimMemory: drop the model now instead of waiting for the idle timer. */
    fun onTrimMemory() {
        scope.launch { unload() }
    }

    private fun ensureLoaded(): Engine? {
        val file = models.active.value ?: return null
        engine?.let { if (loadedPath == file.path) return it }
        close()
        for (rung in profile.backendLadder) {
            if (rung.name in failed(file)) continue
            val eng = Engine(EngineConfig(modelPath = file.path, backend = rung.toLiteRt(), cacheDir = context.cacheDir.path))
            try {
                eng.initialize()
            } catch (e: CancellationException) {
                eng.close(); throw e
            } catch (e: Throwable) {
                eng.close()
                markFailed(file, rung)
                continue
            }
            engine = eng
            loadedPath = file.path
            _loaded.value = rung
            return eng
        }
        return null
    }

    private fun close() {
        engine?.close()
        engine = null
        loadedPath = null
        _loaded.value = null
    }

    private fun LlmBackend.toLiteRt(): Backend = when (this) {
        LlmBackend.NPU -> Backend.NPU(nativeLibraryDir = context.applicationInfo.nativeLibraryDir)
        LlmBackend.GPU -> Backend.GPU()
        LlmBackend.CPU -> Backend.CPU()
    }

    private fun tooHot(): Boolean = power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE

    // Keyed by file name and size, so importing a different model retries every backend.
    private fun key(file: File) = "failed:${file.name}:${file.length()}"
    private fun failed(file: File): Set<String> = prefs.getStringSet(key(file), emptySet()).orEmpty()
    private fun markFailed(file: File, rung: LlmBackend) = prefs.edit { putStringSet(key(file), failed(file) + rung.name) }

    private companion object {
        // Low temperature: answers should restate the user's own data, not get creative.
        val CONVERSATION = ConversationConfig(samplerConfig = SamplerConfig(topK = 40, topP = 0.95, temperature = 0.2))
    }
}
