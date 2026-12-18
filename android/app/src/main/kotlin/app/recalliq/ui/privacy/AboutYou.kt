package app.recalliq.ui.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.Profile
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.ProfileStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class AboutYouState(
    val profile: Profile = Profile(),
    /** The holder name on most of your ID cards, offered as your name until you set one. */
    val suggestion: Pair<String, Int>? = null,
    val saved: Boolean = false,
)

@HiltViewModel
class AboutYouViewModel @Inject constructor(
    private val store: ProfileStore,
    private val repository: MemoryRepository,
) : ViewModel() {
    val state = MutableStateFlow(AboutYouState())

    init {
        viewModelScope.launch {
            val profile = store.load()
            state.update { it.copy(profile = profile, saved = profile.name.isNotBlank()) }
            if (profile.name.isBlank()) {
                val names = repository.observeAll().first().filter { it.kind == ItemKind.ID }
                    .mapNotNull { item -> item.facts.firstOrNull { it.key == "person" }?.value?.trim()?.takeIf { it.isNotEmpty() } }
                val top = names.groupingBy { it.lowercase() }.eachCount().maxByOrNull { it.value }
                if (top != null && top.value >= 2) {
                    val name = top.key.split(' ').joinToString(" ") { w -> w.replaceFirstChar(Char::titlecase) }
                    state.update { it.copy(suggestion = name to top.value) }
                }
            }
        }
    }

    fun edit(change: (Profile) -> Profile) = state.update { it.copy(profile = change(it.profile), saved = false) }

    fun save() = viewModelScope.launch {
        val clean = state.value.profile.let { p ->
            p.copy(name = p.name.trim(), family = p.family.map { FamilyMember(it.relation.trim(), it.name.trim()) }.filter { it.name.isNotEmpty() })
        }
        // Keep what was learned meanwhile (taught words, picks): only name and family change here.
        store.save(store.load().copy(name = clean.name, family = clean.family))
        state.update { it.copy(profile = clean, saved = true) }
    }
}

/** Your name and family, so "my PAN" and "my wife's Aadhaar" find the right cards. Kept encrypted on this phone. */
@Composable
fun AboutYou(vm: AboutYouViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "So \"my PAN\" or \"my wife's Aadhaar\" finds the right card. Stays encrypted on this phone.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = s.profile.name, onValueChange = { v -> vm.edit { it.copy(name = v) } },
            label = { Text("Your name, as on your cards") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        s.suggestion?.takeIf { s.profile.name.isBlank() }?.let { (name, count) ->
            TextButton(onClick = { vm.edit { it.copy(name = name) } }) { Text("Use \"$name\" (on $count of your cards)") }
        }
        s.profile.family.forEachIndexed { n, member ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = member.relation, onValueChange = { v -> vm.edit { p -> p.copy(family = p.family.mapIndexed { i, m -> if (i == n) m.copy(relation = v) else m }) } },
                    label = { Text("Relation") }, placeholder = { Text("Wife") }, singleLine = true, modifier = Modifier.weight(0.4f),
                )
                OutlinedTextField(
                    value = member.name, onValueChange = { v -> vm.edit { p -> p.copy(family = p.family.mapIndexed { i, m -> if (i == n) m.copy(name = v) else m }) } },
                    label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(0.6f),
                )
                IconButton(onClick = { vm.edit { p -> p.copy(family = p.family.filterIndexed { i, _ -> i != n }) } }) { Icon(Icons.Filled.Clear, "Remove") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.edit { it.copy(family = it.family + FamilyMember("", "")) } }) { Text("Add family member") }
            Button(onClick = { vm.save() }, enabled = !s.saved) { Text(if (s.saved) "Saved" else "Save") }
        }
    }
}
