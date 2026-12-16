package com.edgemind.recalliq.ui.privacy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.edgemind.recalliq.BenchmarkRecorder
import com.edgemind.recalliq.data.privacy.NetworkProof
import com.edgemind.recalliq.domain.port.AnswerEngine
import com.edgemind.recalliq.domain.port.Embedder
import com.edgemind.recalliq.domain.port.MemoryRepository
import com.edgemind.recalliq.ui.components.formatBytes
import com.edgemind.recalliq.ui.theme.Danger
import com.edgemind.recalliq.ui.theme.Ok
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class PrivacyUiState(
    val hasInternetPermission: Boolean = false,
    val bytesSent: Long = 0,
    val itemCount: Int = 0,
    val embedder: String = "",
    val model: String = "",
    val bench: BenchmarkRecorder.Stats = BenchmarkRecorder.Stats(),
)

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    proof: NetworkProof,
    repository: MemoryRepository,
    embedder: Embedder,
    slm: AnswerEngine,
    bench: BenchmarkRecorder,
) : ViewModel() {
    private val bytes = flow { while (true) { emit(proof.bytesSinceLaunch()); delay(1_000) } }

    val state: StateFlow<PrivacyUiState> = combine(bytes, repository.observeAll(), bench.stats) { b, items, stats ->
        PrivacyUiState(
            hasInternetPermission = proof.hasInternetPermission,
            bytesSent = b,
            itemCount = items.size,
            embedder = embedder.name,
            model = if (slm.isAvailable) "Loaded on ${slm.backend}" else "No model imported. Answers come from the fast path.",
            bench = stats,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrivacyUiState())
}

@Composable
fun PrivacyScreen(vm: PrivacyViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Privacy & Benchmark", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Section("Privacy") {
            Line("Internet permission", if (s.hasInternetPermission) "Present" else "Not in the app", good = !s.hasInternetPermission)
            Line("Data sent since launch", formatBytes(s.bytesSent), good = s.bytesSent == 0L)
            Line("Storage", "Encrypted (SQLCipher, key in Android Keystore)", good = true)
            Line("Cloud backup", "Off", good = true)
            Line("OTP messages", "Never indexed", good = true)
        }
        Section("On-device AI") {
            Line("Items indexed", s.itemCount.toString())
            Line("Text reading", "ML Kit, bundled model")
            Line("Search", "${s.embedder} + keyword coverage")
            Line("Language model", s.model)
        }
        Section("Performance") {
            Line("Questions asked", s.bench.count.toString())
            Line("Last answer", s.bench.lastMs?.let { "$it ms" } ?: "–")
            Line("Median (p50)", s.bench.p50Ms?.let { "$it ms" } ?: "–")
            Line("p95", s.bench.p95Ms?.let { "$it ms" } ?: "–")
            Line("Last engine", s.bench.lastEngine?.name?.lowercase()?.replace('_', ' ') ?: "–")
        }
        Text(
            "Check it yourself: aapt dump permissions on the APK lists no INTERNET permission.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun Line(label: String, value: String, good: Boolean? = null) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            Modifier.weight(1.4f),
            color = when (good) { true -> Ok; false -> Danger; null -> Color.Unspecified },
            fontWeight = FontWeight.Medium,
        )
    }
}
