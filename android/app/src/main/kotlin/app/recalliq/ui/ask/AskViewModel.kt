package app.recalliq.ui.ask

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.recalliq.BenchmarkRecorder
import app.recalliq.data.privacy.NetworkProof
import app.recalliq.domain.model.AskResult
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrEngine
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import app.recalliq.domain.usecase.IngestItemUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject

data class AskUiState(
    val query: String = "",
    val busy: Boolean = false,
    val result: AskResult? = null,
    val status: String? = null,
    val bytesSent: Long = 0,
)

@HiltViewModel
class AskViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val ask: AskQuestionUseCase,
    private val ingest: IngestItemUseCase,
    private val ocr: OcrEngine,
    private val bench: BenchmarkRecorder,
    private val proof: NetworkProof,
) : ViewModel() {

    private val _state = MutableStateFlow(AskUiState())
    val state: StateFlow<AskUiState> = _state

    init {
        // Cheap: two kernel counters once a second, only while this screen's ViewModel is alive.
        viewModelScope.launch {
            while (true) {
                _state.update { it.copy(bytesSent = proof.sentSinceLaunch()) }
                delay(1_000)
            }
        }
    }

    fun onQueryChange(q: String) = _state.update { it.copy(query = q) }

    /** Back to the Ask home: empty box, no answer. */
    fun clear() = _state.update { it.copy(query = "", result = null, status = null) }

    fun submit(question: String = _state.value.query) {
        if (question.isBlank()) return
        _state.update { it.copy(query = question, busy = true) }
        viewModelScope.launch(Dispatchers.Default) {
            val result = ask(question.trim())
            bench.record(result.elapsedMs, result.engine)
            _state.update { it.copy(busy = false, result = result) }
        }
    }

    /** Photo picker result -> private copy -> ML Kit OCR -> index. No storage permission needed. */
    fun importImage(uri: Uri) {
        _state.update { it.copy(status = "Reading the image on this phone…") }
        viewModelScope.launch {
            val status = runCatching {
                val id = "import-" + UUID.randomUUID()
                val file = withContext(Dispatchers.IO) {
                    File(context.filesDir, "items").apply { mkdirs() }.resolve("$id.jpg").also { out ->
                        context.contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
                    }
                }
                val fileUri = Uri.fromFile(file).toString()
                val started = System.nanoTime()
                val read = ocr.recognize(fileUri)
                val ms = (System.nanoTime() - started) / 1_000_000
                val raw = RawItem(id, SourceKind.PHOTO, fileUri, "image/jpeg", LocalDate.now().toString())
                when (val r = ingest(raw, read)) {
                    is IngestItemUseCase.Result.Indexed -> "Saved “${r.item.title}”. Read on-device in $ms ms. Ask about it."
                    is IngestItemUseCase.Result.Skipped -> {
                        file.delete()
                        "Nothing saved: ${r.reason}."
                    }
                }
            }.getOrElse { "Could not read that image (${it.message})." }
            _state.update { it.copy(status = status) }
        }
    }
}
