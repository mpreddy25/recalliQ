package app.recalliq.ui.privacy

import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.recalliq.data.sources.TextSource
import app.recalliq.data.sources.TextSources
import app.recalliq.sources.TextSourcesWorker
import app.recalliq.ui.theme.Danger
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

@EntryPoint
@InstallIn(SingletonComponent::class)
interface SourcesEntryPoint { fun textSources(): TextSources }

/** One switch per extra source, off by default. Each asks for its own Android permission when switched on. */
@Composable
fun Sources() {
    val context = LocalContext.current
    val sources = remember { EntryPointAccessors.fromApplication(context.applicationContext, SourcesEntryPoint::class.java).textSources() }
    var tick by remember { mutableIntStateOf(0) }
    // Back from Android settings or a permission dialog: show the new state.
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    var pending by remember { mutableStateOf<TextSource?>(null) }
    fun turnOn(source: TextSource) {
        sources.setEnabled(source, true)
        TextSourcesWorker.start(context, sources)
        tick++
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        pending?.let { if (ok) turnOn(it) }
        pending = null
    }
    val rows = listOf(
        Triple(TextSource.CONTACTS, "Contacts", "Names, numbers, emails, birthdays. Contacts saved as Amma, Anna or Bro answer \"my brother's number\"."),
        Triple(TextSource.SMS, "SMS", "Bank, booking and offer messages. One-time passwords are never saved."),
        Triple(TextSource.CHATS, "Messages & email", "New WhatsApp, Telegram, Signal, Messages, Gmail, Outlook and Yahoo Mail notifications, from now on: for bills, offers and chats. Older chats: WhatsApp → chat → ⋮ → More → Export chat → ReCalliQ. Full emails aren't read: that would need the internet."),
    )
    key(tick) {
        rows.forEach { (source, title, about) ->
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f))
                    Switch(checked = sources.enabled(source), onCheckedChange = { on ->
                        when {
                            !on -> { sources.setEnabled(source, false); TextSourcesWorker.start(context, sources); tick++ }
                            sources.permitted(source) -> turnOn(source)
                            source == TextSource.CHATS -> {
                                sources.setEnabled(source, true); tick++
                                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                            }
                            else -> {
                                pending = source
                                permission.launch(if (source == TextSource.CONTACTS) Manifest.permission.READ_CONTACTS else Manifest.permission.READ_SMS)
                            }
                        }
                    })
                }
                Text(about, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (sources.enabled(source) && !sources.permitted(source)) {
                    Text(if (source == TextSource.CHATS) "Allow ReCalliQ in Notification access to start." else "Permission was turned off in Android settings.", color = Danger)
                } else if (sources.enabled(source)) {
                    Text("%,d saved".format(sources.count(source)), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
    Text(
        "Google Photos: photos saved on this phone are indexed; cloud-only photos aren't reachable without downloading them.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun key(k: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }
