package app.recalliq.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.privacy.PrivacyFilter
import app.recalliq.security.NumberRevealer
import app.recalliq.ui.theme.Teal
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import app.recalliq.data.image.ImageSource
import app.recalliq.domain.model.MemoryItem
import java.io.File

/** "WhatsApp Documents · ticket.pdf": where the source file lives, so the user can find it themselves. */
fun MemoryItem.fileReference(): String? {
    val uri = sourceUri ?: return null
    if (uri.startsWith(ImageSource.ASSET)) return "Sample file in the app"
    val file = Uri.parse(uri).path?.let(::File) ?: return null
    return "${file.parentFile?.name ?: "Phone storage"} · ${file.name}"
}

/** Open and Share for an item's source file. An ID card is opened or shared only after the phone is unlocked. */
@Composable
fun SourceActions(item: MemoryItem, copyValue: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    fun guarded(reason: String, action: () -> Unit) {
        if (item.kind != ItemKind.ID) return action()
        scope.launch { if (revealer(context).unlock(context, reason)) action() }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Copied on this phone only.
        copyValue?.let { v -> TextButton(onClick = { clipboard.setText(AnnotatedString(v)) }) { Text("Copy") } }
        if (item.sourceUri == null) return@Row
        if (item.source == SourceKind.CONTACT || item.source == SourceKind.SMS || item.source == SourceKind.CHAT) {
            // Opened in the Contacts, Messages or chat app; shared as text.
            if (SourceFiles.canView(context, item)) TextButton(onClick = { SourceFiles.view(context, item) }) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                Text(" Open")
            }
            TextButton(onClick = { SourceFiles.share(context, item) }) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Text(" Share")
            }
            return@Row
        }
        TextButton(onClick = { guarded("Open this card") { SourceFiles.open(context, item) } }) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            Text(" Open")
        }
        TextButton(onClick = { guarded("Share this card") { SourceFiles.share(context, item) } }) {
            Icon(Icons.Filled.Share, contentDescription = null)
            Text(" Share")
        }
    }
}

/**
 * The answer as one big value. A masked Aadhaar or PAN gets "Show": after the phone's lock, the full
 * number is read again from the original file and shown until the screen is left. It is never stored.
 */
@Composable
fun AnswerValue(value: String, item: MemoryItem) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var shown by remember(value, item.id) { mutableStateOf<String?>(null) }
    var note by remember(value, item.id) { mutableStateOf<String?>(null) }
    val revealable = PrivacyFilter.isRevealable(value) && item.sourceUri != null
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(shown ?: value, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Teal)
        if (revealable && shown == null) TextButton(onClick = {
            scope.launch {
                val r = revealer(context)
                if (!r.unlock(context, "Show the full number")) return@launch
                shown = r.reveal(item, value)
                note = if (shown == null) "The original file no longer shows this number." else null
            }
        }) {
            Icon(Icons.Filled.Lock, contentDescription = null)
            Text(" Show")
        }
    }
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    SourceActions(item, copyValue = shown ?: value)
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface RevealEntryPoint { fun revealer(): NumberRevealer }

private fun revealer(context: Context) = EntryPointAccessors.fromApplication(context.applicationContext, RevealEntryPoint::class.java).revealer()

object SourceFiles {
    /** Contacts open in the Contacts app, SMS in the Messages app, chats in their app. Never a blank screen. */
    fun view(context: Context, item: MemoryItem) {
        val source = item.sourceUri ?: return
        val intent = when (item.source) {
            SourceKind.CONTACT -> {
                val contact = runCatching { ContactsContract.Contacts.lookupContact(context.contentResolver, Uri.parse(source)) }.getOrNull()
                    ?: return Toast.makeText(context, "This contact is no longer on the phone", Toast.LENGTH_SHORT).show()
                Intent(Intent.ACTION_VIEW, contact)
            }
            SourceKind.SMS -> smsThread(context, source) ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            SourceKind.CHAT -> chatApp(context, item) ?: return
            else -> return open(context, item)
        }
        start(context, intent)
    }

    /** Whether Open can go anywhere for this item. */
    fun canView(context: Context, item: MemoryItem): Boolean = when (item.source) {
        SourceKind.CHAT -> chatApp(context, item) != null
        else -> item.sourceUri != null
    }

    private fun smsThread(context: Context, source: String): Intent? = runCatching {
        context.contentResolver.query(Uri.parse(source), arrayOf("thread_id", "address"), null, null, null)?.use { c ->
            if (!c.moveToFirst()) return null
            val address = c.getString(1)
            if (!address.isNullOrBlank()) Intent(Intent.ACTION_VIEW, Uri.fromParts("sms", address, null)) else null
        }
    }.getOrNull()

    private val CHAT_PACKAGES = mapOf(
        "WhatsApp Business" to "com.whatsapp.w4b", "WhatsApp" to "com.whatsapp", "Telegram" to "org.telegram.messenger",
        "Signal" to "org.thoughtcrime.securesms", "Messages" to "com.google.android.apps.messaging",
        "Gmail" to "com.google.android.gm", "Outlook" to "com.microsoft.office.outlook", "Yahoo Mail" to "com.yahoo.mobile.client.android.mail",
    )

    private fun chatApp(context: Context, item: MemoryItem): Intent? {
        val pkg = CHAT_PACKAGES.entries.firstOrNull { item.text.startsWith(it.key) || item.text.startsWith("Chat with") && it.key == "WhatsApp" }?.value ?: return null
        return context.packageManager.getLaunchIntentForPackage(pkg)
    }

    fun open(context: Context, item: MemoryItem) {
        if (item.source in TEXT_SOURCES) return view(context, item)
        val (uri, mime) = contentUri(context, item) ?: return missing(context)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // No app for this exact type (a .txt on many phones): offer every app that opens files.
        val resolved = context.packageManager.queryIntentActivities(view, 0).isNotEmpty()
        start(context, if (resolved) view else Intent.createChooser(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, if (mime.startsWith("text/")) "text/*" else "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with",
        ))
    }

    fun share(context: Context, item: MemoryItem) {
        val send = if (item.source in TEXT_SOURCES || item.sourceUri == null) {
            // Messages and contacts have no file: share what was read, as text.
            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, item.text.take(MAX_SHARE))
        } else {
            val (uri, mime) = contentUri(context, item) ?: return missing(context)
            Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                .also { it.clipData = ClipData.newRawUri(null, uri) }
        }
        start(context, Intent.createChooser(send, null))
    }

    private val TEXT_SOURCES = setOf(SourceKind.CONTACT, SourceKind.SMS, SourceKind.CHAT)
    private const val MAX_SHARE = 4000

    /** Types Android's own list misses on some phones. */
    private val MIME = mapOf(
        "txt" to "text/plain", "md" to "text/markdown", "csv" to "text/csv", "json" to "application/json", "log" to "text/plain",
        "pdf" to "application/pdf", "doc" to "application/msword", "xls" to "application/vnd.ms-excel", "ppt" to "application/vnd.ms-powerpoint",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "odt" to "application/vnd.oasis.opendocument.text", "rtf" to "application/rtf",
        "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "heic" to "image/heic",
    )

    fun mimeOf(extension: String): String = extension.lowercase().let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it) ?: MIME[it] ?: "*/*" }

    private fun start(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app on this phone can open this file", Toast.LENGTH_SHORT).show()
        }
    }

    private fun missing(context: Context) =
        Toast.makeText(context, "The original file is no longer on this phone", Toast.LENGTH_SHORT).show()

    /** A content:// link other apps may read once; app samples are copied to the cache first. */
    private fun contentUri(context: Context, item: MemoryItem): Pair<Uri, String>? {
        val source = item.sourceUri ?: return null
        val authority = "${context.packageName}.files"
        val file = when {
            source.startsWith(ImageSource.ASSET) -> {
                val path = source.removePrefix(ImageSource.ASSET)
                File(context.cacheDir, "shared/${File(path).name}").also { out ->
                    out.parentFile?.mkdirs()
                    context.assets.open(path).use { input -> out.outputStream().use { input.copyTo(it) } }
                }
            }
            source.startsWith("file://") -> Uri.parse(source).path?.let(::File)
            else -> return Uri.parse(source) to (context.contentResolver.getType(Uri.parse(source)) ?: "*/*")
        }
        if (file == null || !file.exists()) return null
        val mime = mimeOf(file.extension)
        return try {
            FileProvider.getUriForFile(context, authority, file) to mime
        } catch (e: IllegalArgumentException) {
            null // Outside the shared folders FileProvider allows.
        }
    }
}
