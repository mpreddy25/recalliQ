package app.recalliq.ui.ask

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.Answer
import app.recalliq.ui.theme.Teal

/** "Which electricity connection?" with a chip per choice; the one picked before is shown with "change". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChooseAnswer(a: Answer.Choose, onOpenItem: (String, String?) -> Unit, vm: AskViewModel) {
    var chosen by remember(a) { mutableStateOf(a.preselected) }
    var changing by remember(a) { mutableStateOf(false) }
    val pick = chosen
    if (pick != null && !changing) {
        ExactAnswer(a.choices[pick].answer, onOpenItem)
        Text(
            "Showing ${a.choices[pick].label} · change",
            Modifier.fillMaxWidth().clickable { changing = true },
            style = MaterialTheme.typography.bodySmall, color = Teal,
        )
        return
    }
    Text(a.question, style = MaterialTheme.typography.titleLarge)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        a.choices.forEachIndexed { n, c ->
            FilterChip(selected = chosen == n, onClick = { chosen = n; changing = false; vm.pick(a.topic, c.label) }, label = { Text(c.label) })
        }
    }
}

/** "Not right?": the other matches; the one tapped leads next time for this kind of question. */
@Composable
internal fun NotRight(best: Answer.Exact, others: List<Answer.Exact>, topic: String?, onOpenItem: (String, String?) -> Unit, vm: AskViewModel) {
    var shown by remember(best) { mutableStateOf(best) }
    var open by remember(best) { mutableStateOf(false) }
    ExactAnswer(shown, onOpenItem)
    val rest = (listOf(best) + others).filter { it !== shown }
    if (rest.isEmpty() || topic == null) return
    TextButton(onClick = { open = !open }) { Text(if (open) "Hide other matches" else "Not right? Other matches (${rest.size})") }
    if (open) rest.forEach { o ->
        TextButton(onClick = { shown = o; open = false; vm.correct(topic, o.item.id) }) {
            Text("${o.value} · ${o.item.title} · ${o.item.savedOn}")
        }
    }
}

private val RELATIONS = listOf("Younger brother", "Elder brother", "Younger sister", "Elder sister", "Father", "Mother", "Wife", "Husband", "Son", "Daughter", "Uncle", "Aunt", "Cousin", "Friend", AskViewModel.SOMEONE_ELSE)

/**
 * "Who is chinnanna?": first the relation (younger brother, uncle…), then the person from About you or
 * Contacts. Saved as a word only this phone knows, and the person joins the family list.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhoIsAnswer(a: Answer.WhoIs, vm: AskViewModel) {
    val family by produceState(emptyList<app.recalliq.domain.model.FamilyMember>()) { value = vm.family() }
    var relation by remember(a) { mutableStateOf<String?>(null) }
    var typed by remember(a) { mutableStateOf("") }
    var suggestions by remember(a) { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(typed) { suggestions = vm.suggest(typed.trim()) }
    Text(a.question, style = MaterialTheme.typography.titleLarge)
    Text("Tell me once and I'll remember it on this phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("${a.term.replaceFirstChar(Char::titlecase)} is my:", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RELATIONS.forEach { r -> FilterChip(selected = relation == r, onClick = { relation = r }, label = { Text(r) }) }
    }
    val r = relation ?: return
    val key = PeopleInQuestion.relationOf(r.substringAfterLast(' ')) ?: r.lowercase()
    val sameRelation = family.filter { PeopleInQuestion.relationOf(it.relation) == key }
    Text("Who is your ${r.lowercase()}?", style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (sameRelation.map { it.name } + suggestions).distinct().forEach { n -> AssistChip(onClick = { vm.teach(a.term, n, r) }, label = { Text(n) }) }
    }
    OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search Contacts or type the name") })
    var phone by remember(a) { mutableStateOf("") }
    if (r == AskViewModel.SOMEONE_ELSE) OutlinedTextField(phone, { phone = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Phone number (optional)") })
    if (typed.isNotBlank()) Button(onClick = { vm.teach(a.term, typed, r, phone.ifBlank { null }) }) { Text("Save") }
}
