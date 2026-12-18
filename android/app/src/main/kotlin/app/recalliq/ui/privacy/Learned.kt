package app.recalliq.ui.privacy

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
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
import app.recalliq.domain.answer.FollowUp
import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.Profile
import app.recalliq.domain.port.ProfileStore
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LearnedEntryPoint { fun profiles(): ProfileStore }

/** Words the user taught and answers they picked, all kept encrypted on the phone. Each can be deleted. */
@Composable
fun Learned() {
    val context = LocalContext.current
    val store = remember { EntryPointAccessors.fromApplication(context.applicationContext, LearnedEntryPoint::class.java).profiles() }
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<Profile?>(null) }
    LaunchedEffect(Unit) { profile = store.load() }
    val p = profile ?: return
    fun save(next: Profile) { profile = next; scope.launch { store.save(next) } }
    if (p.aliases.isEmpty() && p.picks.isEmpty()) {
        Text("Nothing yet. When you answer \"Who is …?\" or pick among several answers, it shows here.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    p.aliases.forEach { (word, target) ->
        Entry("\"$word\" means ${target.removePrefix(PeopleInQuestion.RELATION_PREFIX).let { if (target.startsWith(PeopleInQuestion.RELATION_PREFIX)) "your $it" else it }}") {
            save(p.copy(aliases = p.aliases - word))
        }
    }
    p.picks.forEach { (topic, pick) ->
        val what = if (pick.key.startsWith("item:")) "a corrected answer" else pick.key
        val default = if (pick.count >= FollowUp.DEFAULT_AFTER || pick.key.startsWith("item:")) "used first" else "picked once"
        Entry("For \"$topic\": $what ($default)") { save(p.copy(picks = p.picks - topic)) }
    }
    TextButton(onClick = { save(p.copy(aliases = emptyMap(), picks = emptyMap())) }) { Text("Forget all") }
}

@Composable
private fun Entry(text: String, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = onDelete) { Text("Delete") }
    }
}
