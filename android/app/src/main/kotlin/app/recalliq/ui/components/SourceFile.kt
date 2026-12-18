package app.recalliq.ui.components

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.layout.Row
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

/** Open and Share for an item's source file. Shown only when the item came from a file. */
@Composable
fun SourceActions(item: MemoryItem) {
    if (item.sourceUri == null) return
    val context = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { SourceFiles.open(context, item) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
            Text(" Open")
        }
        TextButton(onClick = { SourceFiles.share(context, item) }) {
            Icon(Icons.Filled.Share, contentDescription = null)
            Text(" Share")
        }
    }
}

object SourceFiles {
    fun open(context: Context, item: MemoryItem) {
        val (uri, mime) = contentUri(context, item) ?: return missing(context)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(context, view)
    }

    fun share(context: Context, item: MemoryItem) {
        val (uri, mime) = contentUri(context, item) ?: return missing(context)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(null, uri)
        start(context, Intent.createChooser(send, null))
    }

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
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase()) ?: "*/*"
        return try {
            FileProvider.getUriForFile(context, authority, file) to mime
        } catch (e: IllegalArgumentException) {
            null // Outside the shared folders FileProvider allows.
        }
    }
}
