package app.recalliq.ui.privacy

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.recalliq.BenchmarkRecorder
import app.recalliq.ai.DeviceProfile
import app.recalliq.ai.DeviceTier
import app.recalliq.ai.LiteRtLmAnswerEngine
import app.recalliq.ai.ModelStore
import app.recalliq.data.files.FileIndexer
import app.recalliq.data.privacy.NetworkProof
import app.recalliq.domain.port.Embedder
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.index.IndexFilesWorker
import app.recalliq.ui.components.formatBytes
import app.recalliq.ui.theme.Danger
import app.recalliq.ui.theme.Ok
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PrivacyUiState(
    val hasInternetPermission: Boolean = false,
    val bytesSent: Long = 0,
    val itemCount: Int = 0,
    val embedder: String = "",
    val model: String = "",
    val device: String = "",
    val canImport: Boolean = false,
    val bench: BenchmarkRecorder.Stats = BenchmarkRecorder.Stats(),
)

@HiltViewModel
class PrivacyViewModel @Inject constructor(
    proof: NetworkProof,
    repository: MemoryRepository,
    embedder: Embedder,
    private val profile: DeviceProfile,
    private val models: ModelStore,
    private val slm: LiteRtLmAnswerEngine,
    bench: BenchmarkRecorder,
    private val files: FileIndexer,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val fileIndex: StateFlow<FileIndexer.Status> = files.status.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FileIndexer.Status())

    fun hasFileAccess() = files.hasAccess()

    fun setFileIndexing(on: Boolean) {
        files.setEnabled(on)
        if (on) IndexFilesWorker.start(context) else IndexFilesWorker.stop(context)
    }

    /** Result of the last model import, shown under the button. */
    val importMessage = MutableStateFlow<String?>(null)

    fun importModel(uri: Uri) {
        importMessage.value = "Copying model…"
        viewModelScope.launch { importMessage.value = models.import(uri) ?: "Model ready. It loads on the first question that needs it." }
    }

    private val bytes = flow { while (true) { emit(proof.bytesSinceLaunch()); delay(1_000) } }

    val state: StateFlow<PrivacyUiState> = combine(bytes, repository.observeCount(), bench.stats, slm.loaded, models.active) { b, itemCount, stats, loaded, active ->
        PrivacyUiState(
            hasInternetPermission = proof.hasInternetPermission,
            bytesSent = b,
            itemCount = itemCount,
            embedder = embedder.name,
            model = when {
                profile.tier == DeviceTier.LITE -> "Not used on this phone. Answers come from the fast path."
                active == null -> "No model imported. Answers come from the fast path."
                loaded != null -> "${active.name}, loaded on $loaded"
                else -> "${active.name}, loads on demand (${slm.backend ?: "no working backend"})"
            },
            device = "${profile.tier.label} · ${"%.1f".format(profile.totalRamBytes / (1024.0 * 1024 * 1024))} GB RAM · Android ${profile.release}",
            canImport = profile.tier != DeviceTier.LITE,
            bench = stats,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PrivacyUiState())
}

@Composable
fun PrivacyScreen(vm: PrivacyViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    val importMessage by vm.importMessage.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Privacy & Performance", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        Section("Privacy") {
            Line("Internet permission", if (s.hasInternetPermission) "Present" else "Not in the app", good = !s.hasInternetPermission)
            Line("Data sent since launch", formatBytes(s.bytesSent), good = s.bytesSent == 0L)
            Line("Storage", "Encrypted (SQLCipher, key in Android Keystore)", good = true)
            Line("Cloud backup", "Off", good = true)
            Line("OTP messages", "Never indexed", good = true)
        }
        Section("Your files") { FileIndexing(vm) }
        Section("On-device AI") {
            Line("Items indexed", s.itemCount.toString())
            Line("Text reading", "ML Kit, bundled model")
            Line("Search", "${s.embedder} + keyword coverage")
            Line("Device tier", s.device)
            Line("Language model", s.model)
            if (s.canImport) {
                Button(onClick = { picker.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("Import model file (.litertlm)") }
                importMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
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

/** Off by default. Turning it on sends the user to Android's own "All files access" page first. */
@Composable
private fun FileIndexing(vm: PrivacyViewModel) {
    val s by vm.fileIndex.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val startIfAllowed = { if (vm.hasFileAccess()) vm.setFileIndexing(true) }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { startIfAllowed() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { startIfAllowed() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Index all files on this phone", Modifier.weight(1f))
        Switch(
            checked = s.enabled,
            onCheckedChange = { on ->
                when {
                    !on -> vm.setFileIndexing(false)
                    vm.hasFileAccess() -> vm.setFileIndexing(true)
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> settings.launch(
                        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null)),
                    )
                    else -> permission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            },
        )
    }
    Text(
        "Reads photos, screenshots, PDFs and text files. System folders and other apps' private data are skipped.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (s.enabled && !vm.hasFileAccess()) Text("File access was turned off in Android settings.", color = Danger)
    if (s.enabled || s.indexed > 0) {
        Line("Progress", "${s.indexed} files indexed, ${s.pending} pending")
        val lastRun = if (s.lastRunMillis == 0L) "–" else DateUtils.getRelativeTimeSpanString(s.lastRunMillis).toString()
        Line("Last run", if (s.running) "Running now" else lastRun)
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
