package app.recalliq.sources

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import app.recalliq.data.sources.TextSources
import app.recalliq.domain.text.ChatExport
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream
import javax.inject.Inject

/**
 * Share target for WhatsApp's "Export chat": the .txt (or the .zip with it) is read on the phone and
 * saved as one searchable item per day. Photos inside the zip are not read.
 */
@AndroidEntryPoint
class ChatImportActivity : ComponentActivity() {
    @Inject lateinit var sources: TextSources

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = streams(intent)
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val chat = subject.substringAfter("WhatsApp Chat with ", "").ifBlank { subject.ifBlank { "a chat" } }
        lifecycleScope.launch {
            val days = withContext(Dispatchers.IO) {
                uris.sumOf { uri ->
                    val text = runCatching { readChat(uri) }.getOrNull().orEmpty()
                    val name = chat.takeIf { it != "a chat" } ?: fileChatName(uri) ?: chat
                    ChatExport.parse(text, name).count { day ->
                        sources.addMessage("export-${name.hashCode()}-${day.date}", toMillis(day.date), day.text)
                    }
                }
            }
            Toast.makeText(this@ChatImportActivity, if (days > 0) "Saved $days days of chat on this phone" else "No chat messages found", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun streams(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(parcel(intent))
        Intent.ACTION_SEND_MULTIPLE -> parcels(intent)
        else -> emptyList()
    }

    @Suppress("DEPRECATION")
    private fun parcel(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun parcels(i: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    /** The chat text, from a .txt or from the first .txt inside a .zip. At most 20 MB is read. */
    private fun readChat(uri: Uri): String {
        val type = contentResolver.getType(uri).orEmpty()
        contentResolver.openInputStream(uri)!!.use { input ->
            if (!type.contains("zip") && !uri.toString().endsWith(".zip")) return input.bufferedReader().readText().take(MAX_CHARS)
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: return ""
                    if (entry.name.endsWith(".txt") && !entry.name.contains("..")) return zip.bufferedReader().readText().take(MAX_CHARS)
                }
            }
        }
    }

    private fun fileChatName(uri: Uri) = uri.lastPathSegment?.substringAfterLast('/')?.substringAfter("WhatsApp Chat with ", "")
        ?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }

    private fun toMillis(date: String) = runCatching {
        java.time.LocalDate.parse(date).atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrDefault(System.currentTimeMillis())

    private companion object { const val MAX_CHARS = 20_000_000 }
}
