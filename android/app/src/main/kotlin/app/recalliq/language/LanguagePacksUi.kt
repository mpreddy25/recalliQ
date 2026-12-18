package app.recalliq.language

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LanguagePacksEntryPoint { fun packs(): LanguagePacks }

@Composable
fun rememberLanguagePacks(): LanguagePacks {
    val context = LocalContext.current
    return remember { EntryPointAccessors.fromApplication(context.applicationContext, LanguagePacksEntryPoint::class.java).packs() }
}

/** Privacy → Languages: which translation packs are on the phone, with Download and Delete. */
@Composable
fun LanguagePacksSection() {
    val packs = rememberLanguagePacks()
    val states by packs.states.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var mobile by remember { mutableStateOf(packs.useMobileData) }
    LaunchedEffect(Unit) { packs.refresh() }
    Text(
        "For whole questions written in Telugu, Hindi or another script. Each pack is about 30 MB, downloaded once from Google's servers when you tap Download; translating then works offline.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    packs.packs.forEach { p ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, Modifier.weight(1f))
            when (states[p.code]) {
                LanguagePacks.State.READY -> TextButton(onClick = { scope.launch { packs.delete(p.code) } }) { Text("On phone · Delete") }
                LanguagePacks.State.DOWNLOADING -> Text("Downloading…", style = MaterialTheme.typography.bodySmall)
                LanguagePacks.State.FAILED -> TextButton(onClick = { scope.launch { packs.download(p.code) } }) { Text("Failed · Retry") }
                else -> TextButton(onClick = { scope.launch { packs.download(p.code) } }) { Text("Download") }
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Use mobile data", Modifier.weight(1f))
        Switch(mobile, { mobile = it; packs.useMobileData = it })
    }
}

/** Shown under an answer when the question's language needs its pack. */
@Composable
fun NeedsPackPrompt(code: String) {
    val packs = rememberLanguagePacks()
    val states by packs.states.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    Text("To understand whole ${packs.name(code)} sentences, translate with an on-device model (≈30 MB, one-time).", style = MaterialTheme.typography.bodySmall)
    when (states[code]) {
        LanguagePacks.State.DOWNLOADING -> Text("Downloading…", style = MaterialTheme.typography.bodySmall)
        LanguagePacks.State.READY -> Text("Ready. Ask again.", style = MaterialTheme.typography.bodySmall)
        else -> Button(onClick = { scope.launch { packs.download(code) } }) { Text("Download ${packs.name(code)}") }
    }
}
