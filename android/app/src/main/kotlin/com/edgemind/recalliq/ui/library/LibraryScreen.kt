package com.edgemind.recalliq.ui.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.edgemind.recalliq.domain.model.ItemKind
import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.port.MemoryRepository
import com.edgemind.recalliq.ui.components.headline
import com.edgemind.recalliq.ui.components.label
import com.edgemind.recalliq.ui.theme.Teal
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class LibraryUiState(val items: List<MemoryItem> = emptyList(), val filter: ItemKind? = null, val total: Int = 0)

@HiltViewModel
class LibraryViewModel @Inject constructor(repository: MemoryRepository) : ViewModel() {
    private val filter = MutableStateFlow<ItemKind?>(null)

    val state: StateFlow<LibraryUiState> = combine(repository.observeAll(), filter) { all, f ->
        LibraryUiState(if (f == null) all else all.filter { it.kind == f }, f, all.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setFilter(kind: ItemKind?) { filter.value = if (filter.value == kind) null else kind }
}

@Composable
fun LibraryScreen(onOpenItem: (String) -> Unit, vm: LibraryViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Library", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 20.dp))
        Text("${state.total} items indexed on this phone", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ItemKind.entries.forEach { kind ->
                FilterChip(selected = state.filter == kind, onClick = { vm.setFilter(kind) }, label = { Text(kind.label()) })
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(state.items, key = { it.id }) { item ->
                Card(Modifier.fillMaxWidth().clickable { onOpenItem(item.id) }) {
                    Column(Modifier.padding(16.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium)
                        item.headline()?.let { Text(it, color = Teal) }
                        Text(
                            "${item.kind.label()} · ${item.source.name.lowercase().replace('_', ' ')} · ${item.savedAt}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
