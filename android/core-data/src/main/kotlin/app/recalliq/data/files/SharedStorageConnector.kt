package app.recalliq.data.files

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.port.SourceConnector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** The user's own files on shared storage, newest first. Other apps' private folders, hidden files and caches are skipped. */
class SharedStorageConnector(private val context: Context) : SourceConnector {

    override val source = SourceKind.FILE

    fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager()
        else context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun exists(uri: String): Boolean = Uri.parse(uri).path?.let { File(it).exists() } ?: false

    override fun newItems(sinceMillis: Long): Flow<RawItem> = flow {
        @Suppress("DEPRECATION") // MediaStore hides documents; all-files access is what this source is for.
        val root = Environment.getExternalStorageDirectory()
        val found = root.walkTopDown()
            .onEnter { it == root || !isSystemFolder(it, root) }
            .filter { it.isFile && !it.name.startsWith(".") && it.extension.lowercase() in MIME_TYPES }
            // Read size and date once, so a file that changes mid-scan cannot break the sort.
            .map { Triple(it, it.length(), it.lastModified()) }
            .filter { (_, size, modified) -> size in 1..MAX_BYTES && modified > sinceMillis }
            .sortedByDescending { it.third }
            .map { (file, size, modified) -> toRawItem(file, size, modified) }
        emitAll(found.asFlow())
    }.flowOn(Dispatchers.IO)

    private fun isSystemFolder(dir: File, root: File): Boolean {
        val name = dir.name.lowercase()
        // Android/media stays in: WhatsApp and similar apps keep the user's received files there.
        val otherAppsData = dir.parentFile?.parentFile == root && dir.parentFile?.name == "Android" && name != "media"
        // WhatsApp statuses are other people's 24-hour posts, not the user's files (".Statuses" is caught as hidden too).
        // WhatsApp stickers are drawings with no text worth reading.
        val stickers = name.endsWith("stickers") && dir.path.contains("whatsapp", ignoreCase = true)
        return otherAppsData || stickers || name.startsWith(".") || name == "cache" || name == "lost.dir"
    }

    private fun toRawItem(file: File, size: Long, modified: Long): RawItem {
        val mime = MIME_TYPES.getValue(file.extension.lowercase())
        return RawItem(
            // Path + size + date: re-runs are idempotent and an edited file counts as new.
            id = "file-" + sha256("${file.path}|$size|$modified").take(32),
            source = when {
                mime == PDF -> SourceKind.PDF
                !mime.startsWith("image/") -> SourceKind.FILE
                file.path.contains("screenshot", ignoreCase = true) -> SourceKind.SCREENSHOT
                else -> SourceKind.PHOTO
            },
            uri = Uri.fromFile(file).toString(),
            mimeType = mime,
            savedAt = LocalDateTime.ofInstant(Instant.ofEpochMilli(modified), ZoneId.systemDefault()).truncatedTo(ChronoUnit.SECONDS).toString(),
        )
    }

    private fun sha256(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val PDF = "application/pdf"
        private const val MAX_BYTES = 50L * 1024 * 1024
        private val MIME_TYPES = mapOf(
            "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png", "webp" to "image/webp", "heic" to "image/heic",
            "pdf" to PDF, "txt" to "text/plain", "md" to "text/markdown", "csv" to "text/csv",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        )
        val OFFICE_TYPES = MIME_TYPES.filterKeys { it == "docx" || it == "xlsx" || it == "pptx" }.values.toSet()

        /** Top-level folder names, for counts-only diagnostics: WhatsApp, Telegram and the like. */
        fun folderLabel(path: String): String {
            val p = Uri.decode(path).replace('\\', '/')
            return when {
                "/com.whatsapp.w4b/" in p || "/WhatsApp Business/" in p -> "WhatsApp Business"
                "/WhatsApp/" in p -> "WhatsApp " + (p.substringAfter("/Media/", "").substringBefore('/').removePrefix("WhatsApp ").ifEmpty { "other" })
                "/org.telegram.messenger/" in p || "/Telegram/" in p -> "Telegram"
                else -> "Other"
            }
        }
    }
}
