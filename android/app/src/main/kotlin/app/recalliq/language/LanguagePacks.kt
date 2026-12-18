package app.recalliq.language

import android.content.Context
import android.util.Log
import app.recalliq.domain.port.QueryTranslator
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * ML Kit translation packs for questions in Indian scripts. Packs download only when the user taps
 * Download (Wi-Fi unless they allow mobile data); after that translation runs fully offline.
 */
@Singleton
class LanguagePacks @Inject constructor(@ApplicationContext private val context: Context) : QueryTranslator {
    data class Pack(val code: String, val name: String)
    enum class State { MISSING, DOWNLOADING, READY, FAILED }

    val packs = listOf(
        Pack(TranslateLanguage.TELUGU, "Telugu"), Pack(TranslateLanguage.HINDI, "Hindi"), Pack(TranslateLanguage.TAMIL, "Tamil"),
        Pack(TranslateLanguage.KANNADA, "Kannada"), Pack(TranslateLanguage.MARATHI, "Marathi"), Pack(TranslateLanguage.BENGALI, "Bengali"),
        Pack(TranslateLanguage.GUJARATI, "Gujarati"),
    )
    private val manager = RemoteModelManager.getInstance()
    private val _states = MutableStateFlow<Map<String, State>>(emptyMap())
    val states: StateFlow<Map<String, State>> = _states
    private val prefs = context.getSharedPreferences("language_packs", Context.MODE_PRIVATE)
    var useMobileData: Boolean
        get() = prefs.getBoolean("mobileData", false)
        set(v) { prefs.edit().putBoolean("mobileData", v).apply() }

    private fun model(code: String) = TranslateRemoteModel.Builder(code).build()

    suspend fun refresh() {
        val have = manager.getDownloadedModels(TranslateRemoteModel::class.java).await()?.map { it.language }?.toSet().orEmpty()
        _states.value = packs.associate { p -> p.code to if (p.code in have) State.READY else (_states.value[p.code].takeIf { it == State.DOWNLOADING } ?: State.MISSING) }
    }

    fun name(code: String) = packs.firstOrNull { it.code == code }?.name ?: code

    /** Started by the user's tap. English is fetched too, as ML Kit translates through it. */
    suspend fun download(code: String): Boolean {
        _states.value = _states.value + (code to State.DOWNLOADING)
        val conditions = DownloadConditions.Builder().apply { if (!useMobileData) requireWifi() }.build()
        val ok = manager.download(model(code), conditions).awaitOk() && manager.download(model(TranslateLanguage.ENGLISH), conditions).awaitOk()
        Log.i(TAG, "pack download ok=$ok")
        _states.value = _states.value + (code to if (ok) State.READY else State.FAILED)
        return ok
    }

    suspend fun delete(code: String) {
        manager.deleteDownloadedModel(model(code)).awaitOk()
        refresh()
    }

    /** The script decides for Telugu, Tamil and others; Language ID tells Hindi from Marathi. */
    private suspend fun languageOf(text: String): String? {
        val counts = text.groupingBy { c ->
            when (c.code) {
                in 0x0C00..0x0C7F -> TranslateLanguage.TELUGU
                in 0x0B80..0x0BFF -> TranslateLanguage.TAMIL
                in 0x0C80..0x0CFF -> TranslateLanguage.KANNADA
                in 0x0980..0x09FF -> TranslateLanguage.BENGALI
                in 0x0A80..0x0AFF -> TranslateLanguage.GUJARATI
                in 0x0900..0x097F -> "deva"
                else -> null
            }
        }.eachCount().filterKeys { it != null }
        val script = counts.maxByOrNull { it.value }?.key ?: return null
        if (script != "deva") return script
        val id = LanguageIdentification.getClient().let { c -> c.identifyLanguage(text).await().also { c.close() } }
        return if (id == TranslateLanguage.MARATHI) TranslateLanguage.MARATHI else TranslateLanguage.HINDI
    }

    override suspend fun toEnglish(text: String): QueryTranslator.Result {
        val lang = languageOf(text) ?: return QueryTranslator.Result.Unavailable
        if (packs.none { it.code == lang }) return QueryTranslator.Result.Unavailable
        val have = manager.isModelDownloaded(model(lang)).await() == true && manager.isModelDownloaded(model(TranslateLanguage.ENGLISH)).await() == true
        if (!have) return QueryTranslator.Result.NeedsPack(lang)
        val client = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(lang).setTargetLanguage(TranslateLanguage.ENGLISH).build())
        return try {
            val english = withTimeoutOrNull(3000) { client.translate(text).await() }
            Log.i(TAG, "translated=${english != null}")
            english?.takeIf { it.isNotBlank() }?.let { QueryTranslator.Result.English(it) } ?: QueryTranslator.Result.Unavailable
        } finally { client.close() }
    }

    companion object { const val TAG = "RecalliqLang" }
}

private suspend fun <T> Task<T>.await(): T? = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resume(null) }
}

private suspend fun Task<Void>.awaitOk(): Boolean = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(true) }
    addOnFailureListener { e -> Log.i(LanguagePacks.TAG, "pack task failed: ${e.javaClass.simpleName}"); c.resume(false) }
}
