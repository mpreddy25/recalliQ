package app.recalliq.ui.ask

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.AnswerEngineKind
import app.recalliq.domain.model.AskResult
import app.recalliq.domain.model.MemoryItem
import app.recalliq.ui.components.AnswerValue
import app.recalliq.ui.components.SourceActions
import app.recalliq.ui.components.fileReference
import app.recalliq.ui.components.PrivacyBadge
import app.recalliq.ui.components.label
import app.recalliq.ui.theme.Teal

private val SUGGESTIONS = listOf(
    "When does my AC warranty expire?",
    "What's my flight PNR?",
    "What was the Wi-Fi password at the cafe?",
    "How much did I pay Lakshmi Kirana?",
    "What is Priya's phone number?",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskScreen(onOpenItem: (id: String, highlight: String?) -> Unit, vm: AskViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(vm::importImage) }
    // Back clears a question or answer first; on the empty Ask home it leaves the app as usual.
    BackHandler(enabled = state.query.isNotEmpty() || state.result != null) { vm.clear() }
    val voice = rememberVoice()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("ReCalliQ", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Teal)
            Spacer(Modifier.weight(1f))
            PrivacyBadge(state.bytesSent)
        }
        Text("Ask anything you saved. It never leaves this phone.", color = MaterialTheme.colorScheme.onSurfaceVariant)

        OutlinedTextField(
            value = state.query,
            onValueChange = vm::onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("e.g. When is my electricity bill due?") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.submit() }),
            trailingIcon = {
                Row {
                    if (state.query.isNotEmpty()) IconButton(onClick = vm::clear) { Icon(Icons.Filled.Clear, "Clear") }
                    MicButton(voice, onPartial = vm::onQueryChange, onFinal = { vm.submit(it) })
                    IconButton(onClick = { vm.submit() }) { Icon(Icons.Filled.Search, "Ask") }
                }
            },
        )
        VoiceBar(voice)
        state.result?.understood?.let { u ->
            Text("Understood as: $u", Modifier.clickable { vm.onQueryChange(u) }, style = MaterialTheme.typography.bodySmall, color = Teal)
        }
        state.result?.needsLanguagePack?.let { app.recalliq.language.NeedsPackPrompt(it) }

        FilledTonalButton(onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Icon(Icons.Filled.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add a photo or screenshot")
        }
        state.status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }

        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val result = state.result
        if (result == null) {
            Text("Try asking", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SUGGESTIONS.forEach { AssistChip(onClick = { vm.submit(it) }, label = { Text(it) }) }
            }
        } else {
            AnswerCard(result, onOpenItem, vm, voice)
        }
    }
}

/** What read-aloud says: the answer's sentence, or the follow-up question. */
private fun spoken(a: Answer): String? = when (a) {
    is Answer.Exact -> a.sentence
    is Answer.Best -> a.best.sentence
    is Answer.Several -> a.answers.firstOrNull()?.sentence
    is Answer.Choose -> a.question
    is Answer.WhoIs -> a.question
    is Answer.Generated -> a.text
    else -> null
}

/** The Answer view: the answer first, then the exact source to tap through to. */
@Composable
private fun AnswerCard(result: AskResult, onOpenItem: (String, String?) -> Unit, vm: AskViewModel, voice: Voice) {
    val engine = when (result.engine) {
        AnswerEngineKind.FAST_PATH -> "fast path, no model"
        AnswerEngineKind.SLM_GPU -> "on-device model, GPU"
        AnswerEngineKind.SLM_CPU -> "on-device model, CPU"
        AnswerEngineKind.SLM_NPU -> "on-device model, NPU"
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            spoken(result.answer)?.let { s -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { SpeakButton(voice, s) } }
            when (val a = result.answer) {
                Answer.NotFound -> {
                    Text("Not found", style = MaterialTheme.typography.titleLarge)
                    Text("Nothing saved on this phone matches that. ReCalliQ doesn't guess.")
                }
                is Answer.Exact -> ExactAnswer(a, onOpenItem)
                is Answer.Choose -> ChooseAnswer(a, onOpenItem, vm)
                is Answer.WhoIs -> WhoIsAnswer(a, vm)
                is Answer.Best -> {
                    NotRight(a.best, a.others, result.topic, onOpenItem, vm)
                    if (a.others.isNotEmpty()) {
                        var open by remember(a) { mutableStateOf(false) }
                        TextButton(onClick = { open = !open }) {
                            Text(if (open) "Hide other matches" else "Other matches (${a.others.size.coerceAtMost(2)})")
                        }
                        if (open) a.others.take(2).forEach { one ->
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { ExactAnswer(one, onOpenItem) }
                            }
                        }
                    }
                }
                is Answer.Mentions -> {
                    Text(a.title ?: "No exact match", style = MaterialTheme.typography.titleLarge)
                    Text(if (a.title != null) "Other places to look:" else "No number on this phone is tied to that name. Other places this name appears:")
                    a.items.forEach { item -> SourceRow("${item.title} · ${item.kind.label()} · saved ${item.savedOn}", item) { onOpenItem(item.id, null) } }
                }
                is Answer.Several -> {
                    // The newest answer; the rest one tap away.
                    NotRight(a.answers.first(), a.answers.drop(1), result.topic, onOpenItem, vm)
                    val rest = a.answers.drop(1)
                    if (rest.isNotEmpty()) {
                        var more by remember(a) { mutableStateOf(false) }
                        TextButton(onClick = { more = !more }) { Text(if (more) "Show less" else "Show more (${rest.size})") }
                        if (more) rest.forEach { one ->
                            OutlinedCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { ExactAnswer(one, onOpenItem) }
                            }
                        }
                    }
                }
                is Answer.Generated -> {
                    Text(a.text, style = MaterialTheme.typography.bodyLarge)
                    a.citations.forEachIndexed { i, item -> SourceRow("[${i + 1}] ${item.title}", item) { onOpenItem(item.id, null) } }
                }
            }
            result.tip?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Teal) }
            Text(
                "Answered on this phone in ${result.elapsedMs} ms · $engine",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Just the answer: a short label, the value, and Copy / Open / Share. The file's text stays on its own screen. */
@Composable
internal fun ExactAnswer(a: Answer.Exact, onOpenItem: (String, String?) -> Unit) {
    val from = if (a.label.contains(" from ")) a.label else "${a.label} · from ${a.item.title}"
    Text(from, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    AnswerValue(a.value, a.item)
    Text(
        "Saved ${a.item.savedOn} · Details  ›",
        modifier = Modifier.clickable { onOpenItem(a.item.id, a.value) },
        style = MaterialTheme.typography.bodySmall,
        color = Teal,
    )
}

@Composable
private fun SourceRow(text: String, item: MemoryItem, onClick: () -> Unit) {
    Text(
        "$text  ›",
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(top = 6.dp),
        style = MaterialTheme.typography.bodyMedium,
        color = Teal,
    )
    SourceActions(item)
}
