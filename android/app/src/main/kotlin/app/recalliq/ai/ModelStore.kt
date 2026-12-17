package app.recalliq.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Model files live in app-private storage. They arrive through an in-app download the user starts
 * (ModelDownloadWorker), the "Import model file" picker, or adb push into files/models/.
 */
class ModelStore(private val context: Context, private val profile: DeviceProfile) {
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
    private val _files = MutableStateFlow(all())
    /** Every installed model. */
    val files: StateFlow<List<File>> = _files
    private val _active = MutableStateFlow(pick())
    /** The model the answer engine should load, or null if none fits this phone. */
    val active: StateFlow<File?> = _active

    fun all(): List<File> = dir.listFiles { f -> f.extension == EXTENSION }?.sortedBy { it.length() }.orEmpty()

    /** Copies a picked .litertlm file into app storage. Returns an error message, or null on success. */
    suspend fun import(uri: Uri): String? = withContext(Dispatchers.IO) {
        val name = displayName(uri) ?: "model.$EXTENSION"
        if (!name.endsWith(".$EXTENSION")) return@withContext "Pick a .$EXTENSION model file."
        val target = File(dir, name)
        val tmp = File(dir, "$name.part")
        val copied = runCatching {
            context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it, 1 shl 20) } }
            check(tmp.renameTo(target)) { "could not save the file" }
        }
        if (copied.isFailure) {
            tmp.delete()
            return@withContext "Import failed: ${copied.exceptionOrNull()?.message}"
        }
        refresh()
        if (_active.value == null) "Saved, but this phone has too little memory for that model. Try a smaller one." else null
    }

    fun isInstalled(model: CatalogModel) = File(dir, model.fileName).length() == model.sizeBytes

    /** Where a download is written until it is complete and verified. */
    fun partFile(model: CatalogModel) = File(dir, "${model.fileName}.download.part")

    /** Turns a verified download into an installed model. */
    fun install(model: CatalogModel): Boolean = partFile(model).renameTo(File(dir, model.fileName)).also { refresh() }

    private fun refresh() {
        _files.value = all()
        _active.value = pick()
    }

    /** Largest model that fits the device tier: better answers when the phone can afford them. */
    private fun pick(): File? = all().lastOrNull { it.length() <= profile.maxModelBytes }

    private fun displayName(uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private companion object {
        const val EXTENSION = "litertlm"
    }
}
