package app.recalliq.ui.item

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.recalliq.data.image.ImageSource
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.WordBox
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.ui.components.AnswerValue
import app.recalliq.ui.components.SourceActions
import app.recalliq.ui.components.fileReference
import app.recalliq.ui.components.label
import app.recalliq.ui.theme.Amber
import app.recalliq.ui.theme.Teal
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val MAX_FIELDS = 8

data class ItemUiState(
    val item: MemoryItem? = null,
    val image: ImageSource.Decoded? = null,
    val highlighted: List<WordBox> = emptyList(),
)

@HiltViewModel
class ItemViewModel @Inject constructor(
    savedState: SavedStateHandle,
    repository: MemoryRepository,
    @ApplicationContext context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(ItemUiState())
    val state: StateFlow<ItemUiState> = _state
    /** The answer that led here, shown on top. */
    val answer: String?

    init {
        // Navigation decodes the arguments; see itemRoute() in MainActivity.
        val id = savedState.get<String>("id").orEmpty()
        val highlight = savedState.get<String>("highlight")
        answer = highlight?.takeIf { it.isNotBlank() }
        viewModelScope.launch {
            val item = repository.get(id) ?: return@launch
            val image = item.sourceUri?.let { uri ->
                withContext(Dispatchers.IO) { runCatching { ImageSource.decode(context, uri, DISPLAY_LONG_EDGE) }.getOrNull() }
            }
            _state.value = ItemUiState(item, image, highlightBoxes(item.words, highlight))
        }
    }

    override fun onCleared() {
        _state.value.image?.bitmap?.recycle()
    }

    companion object {
        private const val DISPLAY_LONG_EDGE = 1600

        private fun norm(s: String) = s.lowercase().filter(Char::isLetterOrDigit)

        /** Boxes of the OCR words that make up the answer value, e.g. "₹42,990" matches the word "42,990". */
        fun highlightBoxes(words: List<WordBox>, value: String?): List<WordBox> {
            if (value.isNullOrBlank()) return emptyList()
            val tokens = value.split(' ').map(::norm).filter { it.length >= 3 || it.any(Char::isDigit) }.toSet()
            return words.filter { norm(it.text) in tokens }
        }
    }
}

@Composable
fun ItemScreen(onBack: () -> Unit, vm: ItemViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val item = state.item
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(item?.title ?: "", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        if (item == null) return@Column
        Text("${item.kind.label()} · saved ${item.savedOn}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        item.fileReference()?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        // The answer first, then the original to open or share. What was read stays one tap away.
        vm.answer?.let { AnswerValue(it, item) } ?: SourceActions(item)
        state.image?.let { HighlightedImage(it, state.highlighted) }
        // Key fields (holder, number, expiry) next; the text read from the file stays closed.
        item.facts.filter { it.key != "relative" }.distinctBy { it.key to it.value }.take(MAX_FIELDS).forEach { fact ->
            Row(Modifier.fillMaxWidth()) {
                Text(fact.label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                val isAnswer = state.highlighted.any { fact.value.contains(it.text) }
                Text(fact.value, fontWeight = FontWeight.SemiBold, color = if (isAnswer) Teal else MaterialTheme.colorScheme.onSurface)
            }
        }
        var details by rememberSaveable { mutableStateOf(false) }
        TextButton(onClick = { details = !details }) { Text(if (details) "Hide extracted text" else "Show extracted text") }
        if (details) Text(item.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The original image with the answer's words boxed, so the user sees exactly where it came from. */
@Composable
private fun HighlightedImage(image: ImageSource.Decoded, boxes: List<WordBox>) {
    val bitmap: Bitmap = image.bitmap
    Box(Modifier.fillMaxWidth().aspectRatio(bitmap.width.toFloat() / bitmap.height)) {
        Image(bitmap.asImageBitmap(), contentDescription = "Source image", contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val scale = size.width / image.originalWidth.coerceAtLeast(1)
            boxes.forEach { b ->
                val pad = 6f
                drawRect(
                    color = Amber,
                    topLeft = Offset(b.x * scale - pad, b.y * scale - pad),
                    size = Size(b.w * scale + 2 * pad, b.h * scale + 2 * pad),
                    style = Stroke(width = 3.dp.toPx()),
                )
            }
        }
    }
}
