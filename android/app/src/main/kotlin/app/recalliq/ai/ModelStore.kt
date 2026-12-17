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
 * Model files live in app-private storage. They arrive through the "Import model file" picker
 * (or adb push into files/models/), never from the network: the app has no INTERNET permission.
 */
class ModelStore(private val context: Context, private val profile: DeviceProfile) {
    private val dir = File(context.filesDir, "models").apply { mkdirs() }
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
        _active.value = pick()
        if (_active.value == null) "Saved, but this phone has too little memory for that model. Try a smaller one." else null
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
