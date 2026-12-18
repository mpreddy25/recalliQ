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
import app.recalliq.domain.answer.FollowUp
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.ProfileStore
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
    private val profiles: ProfileStore,
    private val repository: MemoryRepository,
) : ViewModel() {

    /** Picked a choice for a follow-up question: remembered for that kind of question, on this phone. */
    fun pick(topic: String, label: String) = viewModelScope.launch { profiles.save(FollowUp.picked(profiles.load(), topic, label)) }

    /** "Not right?" → this item: it leads next time this kind of question is asked. */
    fun correct(topic: String, itemId: String) = viewModelScope.launch { profiles.save(FollowUp.picked(profiles.load(), topic, "item:$itemId")) }

    /** "Who is chinnanna?" answered with a name or a relation: saved, then the question is asked again. */
    fun teach(term: String, target: String, relation: String? = null, phone: String? = null) = viewModelScope.launch {
        val p = profiles.load()
        val name = target.trim()
        // Someone not in Contacts: their number is saved as a small note on the phone, so it can be answered.
        phone?.filter { it.isDigit() || it == '+' }?.takeIf { it.length >= 10 }?.let { number ->
            val raw = RawItem("taught-" + name.lowercase().replace(' ', '-'), SourceKind.SHARED, "taught:$name", "text/plain", LocalDate.now().toString() + "T00:00", "$name\nMobile: $number")
            ingest(raw, app.recalliq.domain.port.OcrResult(raw.text.orEmpty(), emptyList()))
            contactNames = null
        }
        // "Younger brother: Anil Kumar" also joins the family list, so "my brother" works too.
        val family = if (relation != null && relation != SOMEONE_ELSE && p.family.none { it.name.equals(name, true) }) p.family + FamilyMember(relation, name) else p.family
        profiles.save(p.copy(aliases = p.aliases + (term.lowercase() to name), family = family))
        submit()
    }

    suspend fun family(): List<FamilyMember> = profiles.load().family

    private var contactNames: List<String>? = null

    companion object { const val SOMEONE_ELSE = "Someone else" }

    /** Saved contact names that start with what is typed, for the "Who is …?" box. */
    suspend fun suggest(typed: String): List<String> {
        val names = contactNames ?: withContext(Dispatchers.Default) { repository.ofKind(ItemKind.CONTACT, 5000).map { it.title }.distinct() }.also { contactNames = it }
        if (typed.length < 2) {
            // Nothing typed: contacts that share the user's surname, or saved under a family word.
            val surname = profiles.load().name.trim().split(' ').filter { it.length > 2 }.map { it.lowercase() }.toSet()
            return names.filter { n -> n.split(' ').any { w -> w.lowercase() in surname || PeopleInQuestion.relationOf(w) != null } }.take(10)
        }
        return names.filter { n -> n.split(' ').any { it.startsWith(typed, ignoreCase = true) } }.take(8)
    }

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
