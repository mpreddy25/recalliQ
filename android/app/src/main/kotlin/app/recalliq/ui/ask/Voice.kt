package app.recalliq.ui.ask

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.recalliq.ui.theme.Teal
import java.util.Locale

/** Languages a question can be spoken in. The words are read into English on the phone afterwards. */
enum class SpeechLanguage(val tag: String, val label: String) {
    ENGLISH("en-IN", "English"), TELUGU("te-IN", "తెలుగు"), HINDI("hi-IN", "हिन्दी"), TAMIL("ta-IN", "தமிழ்"), KANNADA("kn-IN", "ಕನ್ನಡ"),
    MALAYALAM("ml-IN", "മലയാളം"), MARATHI("mr-IN", "मराठी"), BENGALI("bn-IN", "বাংলা"), GUJARATI("gu-IN", "ગુજરાતી"),
}

/** Whether a language can be heard without the internet, as the phone's speech service says. */
enum class Offline { YES, DOWNLOADABLE, NO, UNKNOWN }

/**
 * Speech to text on the phone. Prefers the on-device recogniser (Android 12+); otherwise the default
 * one is asked to stay offline. The online recogniser is used only after the user taps "Use anyway".
 */
class Voice(private val context: Context) {
    private val prefs = context.getSharedPreferences("voice", Context.MODE_PRIVATE)
    var language by mutableStateOf(saved())
        private set
    var listening by mutableStateOf(false)
        private set
    var offline by mutableStateOf(Offline.UNKNOWN)
        private set
    var allowOnline by mutableStateOf(prefs.getBoolean("allowOnline", false))
        private set
    var message by mutableStateOf<String?>(null)
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null

    private fun saved(): SpeechLanguage {
        prefs.getString("language", null)?.let { s -> SpeechLanguage.entries.firstOrNull { it.name == s }?.let { return it } }
        return when (Locale.getDefault().language) { "te" -> SpeechLanguage.TELUGU; "hi" -> SpeechLanguage.HINDI; "ta" -> SpeechLanguage.TAMIL; "kn" -> SpeechLanguage.KANNADA; else -> SpeechLanguage.ENGLISH }
    }

    fun choose(l: SpeechLanguage) { language = l; prefs.edit().putString("language", l.name).apply(); check() }
    fun useAnyway() { allowOnline = true; prefs.edit().putBoolean("allowOnline", true).apply(); message = null }

    private val onDevice get() = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.tag)
        .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !allowOnline)

    /** Asks the speech service whether [language] works offline (Android 13+). */
    fun check() {
        if (Build.VERSION.SDK_INT < 33 || !onDevice) { offline = if (onDevice) Offline.YES else Offline.UNKNOWN; return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        r.checkRecognitionSupport(intent(), ContextCompat.getMainExecutor(context), object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) {
                offline = when {
                    s.installedOnDeviceLanguages.any { it.matches(language.tag) } -> Offline.YES
                    s.pendingOnDeviceLanguages.any { it.matches(language.tag) } -> Offline.DOWNLOADABLE
                    s.supportedOnDeviceLanguages.any { it.matches(language.tag) } -> Offline.DOWNLOADABLE
                    else -> Offline.NO
                }
                r.destroy()
            }
            override fun onError(error: Int) { offline = Offline.UNKNOWN; r.destroy() }
        })
    }

    /** Languages the phone can hear offline now, for the diagnostics log (counts and tags only). */
    fun report(done: (installed: List<String>, downloadable: List<String>) -> Unit) {
        if (Build.VERSION.SDK_INT < 33 || !onDevice) { done(emptyList(), emptyList()); return }
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        r.checkRecognitionSupport(intent(), ContextCompat.getMainExecutor(context), object : RecognitionSupportCallback {
            override fun onSupportResult(s: RecognitionSupport) { done(s.installedOnDeviceLanguages, s.supportedOnDeviceLanguages); r.destroy() }
            override fun onError(error: Int) { done(emptyList(), emptyList()); r.destroy() }
        })
    }

    private fun String.matches(tag: String) = equals(tag, true) || substringBefore('-').equals(tag.substringBefore('-'), true)

    /** The phone's speech service fetches the offline pack for [language]; started by the user's tap. */
    fun download() {
        if (Build.VERSION.SDK_INT < 33) return
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        message = "Downloading ${language.label} for offline use…"
        if (Build.VERSION.SDK_INT >= 34) {
            r.triggerModelDownload(intent(), ContextCompat.getMainExecutor(context), object : ModelDownloadListener {
                override fun onProgress(completedPercent: Int) { message = "Downloading ${language.label}: $completedPercent%" }
                override fun onSuccess() { message = null; check(); r.destroy() }
                override fun onScheduled() { message = "${language.label} will download on Wi-Fi."; r.destroy() }
                override fun onError(error: Int) { message = "Couldn't download ${language.label} ($error)."; r.destroy() }
            })
        } else { r.triggerModelDownload(intent()); r.destroy() }
    }

    fun start(onPartial: (String) -> Unit, onFinal: (String) -> Unit) {
        stop()
        if (!onDevice && !allowOnline && !SpeechRecognizer.isRecognitionAvailable(context)) { message = "No speech service on this phone."; return }
        val r = if (onDevice) SpeechRecognizer.createOnDeviceSpeechRecognizer(context) else SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { listening = true; message = null }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() { listening = false }
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
            override fun onPartialResults(b: Bundle) { b.text()?.let(onPartial) }
            override fun onResults(b: Bundle) { listening = false; b.text()?.takeIf { it.isNotBlank() }?.let(onFinal); stop() }
            override fun onError(error: Int) {
                listening = false
                Log.i(TAG, "speech error=$error onDevice=$onDevice")
                message = when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Didn't catch that. Tap the mic and try again."
                    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                        "${language.label} isn't available offline on this phone yet."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "${language.label} needs its offline pack. Download it below, or Use anyway (online)."
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Allow the microphone to ask by voice."
                    else -> "Voice didn't work (error $error)."
                }
                stop()
            }
        })
        r.startListening(intent())
    }

    fun stop() { recognizer?.destroy(); recognizer = null; listening = false }

    private fun Bundle.text() = getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    /** Reads [text] aloud in the chosen language if a voice for it is installed, else in English. */
    fun speak(text: String) {
        val t = tts
        if (t != null) { say(t, text); return }
        tts = TextToSpeech(context) { status -> if (status == TextToSpeech.SUCCESS) tts?.let { say(it, text) } }
    }

    private fun say(t: TextToSpeech, text: String) {
        val wanted = Locale.forLanguageTag(language.tag)
        val ok = t.isLanguageAvailable(wanted) >= TextToSpeech.LANG_AVAILABLE
        t.language = if (ok) wanted else Locale("en", "IN")
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "answer")
    }

    fun close() { stop(); tts?.shutdown(); tts = null }

    companion object { const val TAG = "RecalliqVoice" }
}

@Composable
fun rememberVoice(): Voice {
    val context = LocalContext.current
    val voice = remember { Voice(context.applicationContext) }
    LaunchedEffect(Unit) { voice.check() }
    DisposableEffect(Unit) { onDispose { voice.close() } }
    return voice
}

@Composable
internal fun MicButton(voice: Voice, onPartial: (String) -> Unit, onFinal: (String) -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) voice.start(onPartial, onFinal) else voice.message = "Allow the microphone to ask by voice."
    }
    IconButton(onClick = {
        when {
            voice.listening -> voice.stop()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> voice.start(onPartial, onFinal)
            else -> permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }) { Icon(if (voice.listening) Icons.Filled.Stop else Icons.Filled.Mic, if (voice.listening) "Stop listening" else "Ask by voice", tint = if (voice.listening) Teal else androidx.compose.ui.graphics.Color.Unspecified) }
}

/** The spoken-language chip, offline status and any voice message, under the question box. */
@Composable
internal fun VoiceBar(voice: Voice) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(onClick = { open = true }, label = { Text("Speak in ${voice.language.label}") })
        DropdownMenu(open, { open = false }) {
            SpeechLanguage.entries.forEach { l -> DropdownMenuItem(text = { Text(l.label) }, onClick = { voice.choose(l); open = false }) }
        }
        when (voice.offline) {
            Offline.YES -> Text("Works offline", style = MaterialTheme.typography.bodySmall, color = Teal)
            Offline.DOWNLOADABLE -> TextButton(onClick = voice::download) { Text("Download for offline") }
            Offline.NO -> if (!voice.allowOnline) TextButton(onClick = voice::useAnyway) { Text("Not offline · Use anyway") }
            Offline.UNKNOWN -> Unit
        }
        if (voice.listening) Text("Listening…", style = MaterialTheme.typography.bodySmall, color = Teal)
    }
    voice.message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
internal fun SpeakButton(voice: Voice, text: String) {
    IconButton(onClick = { voice.speak(text) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "Read aloud") }
}
