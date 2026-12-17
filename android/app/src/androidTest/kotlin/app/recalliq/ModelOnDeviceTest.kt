package app.recalliq

import android.net.TrafficStats
import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.recalliq.ai.ModelCatalog
import app.recalliq.ai.ModelDownloadWorker
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.SourceKind
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.URL

/**
 * Needs a real phone on Wi-Fi. Run with `adb shell am instrument`, not `connectedAndroidTest`,
 * which uninstalls the app and its data afterwards. See android/README.md.
 */
@RunWith(AndroidJUnit4::class)
class ModelOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val app = context.applicationContext as RecalliqApp

    @Test fun onlyTheModelHostIsReachable() {
        assertTrue(runCatching { URL("https://huggingface.co/robots.txt").openStream().use { it.read() } }.isSuccess)
        for (other in listOf("https://www.google.com", "https://firebaselogging-pa.googleapis.com")) {
            val failure = runCatching { URL(other).openStream().use { it.read() } }.exceptionOrNull()
            assertTrue("$other -> $failure", failure is javax.net.ssl.SSLException)
        }
    }

    @Test fun downloadsTheSmallModelAndAnswers() = runBlocking {
        val model = ModelCatalog.models.first()
        val engine = app.answerEngine
        val store = app.models
        val sent = TrafficStats.getUidTxBytes(Process.myUid())
        var started = System.nanoTime()
        if (!store.isInstalled(model)) {
            ModelDownloadWorker.start(context, model, useMobileData = false)
            withTimeout(DOWNLOAD_TIMEOUT_MS) {
                while (!store.isInstalled(model)) {
                    val state = ModelDownloadWorker.observe(context, model).first()
                    if (state is ModelDownloadWorker.State.Failed) throw IOException(state.message)
                    Log.i(TAG, "download $state")
                    delay(10_000)
                }
            }
            Log.i(TAG, "downloaded in ${seconds(started)} s, sent ${TrafficStats.getUidTxBytes(Process.myUid()) - sent} B")
        }
        assertNotNull(store.active.value)

        val note = MemoryItem(
            id = "test", source = SourceKind.SAMPLE, savedAt = "2026-12-01", kind = ItemKind.NOTE, title = "Trek packing list",
            text = "Trek packing list\nCarry two litres of water, a rain jacket and a torch.\nThe guide is called Meera. We start at 5 AM from the temple gate.",
        )
        repeat(2) { run ->
            started = System.nanoTime()
            var first = 0.0
            val text = StringBuilder()
            engine.answer("Where do we start and who is the guide?", listOf(note)).collect { if (text.isEmpty()) first = seconds(started); text.append(it) }
            Log.i(TAG, "run $run on ${engine.loaded.value}: first token $first s, total ${seconds(started)} s: $text")
            assertTrue(text.contains("Meera"))
        }
        engine.unload()
        assertEquals(null, engine.loaded.value)
    }

    private fun seconds(since: Long) = (System.nanoTime() - since) / 1e9

    private companion object {
        const val TAG = "ModelOnDeviceTest"
        const val DOWNLOAD_TIMEOUT_MS = 40L * 60 * 1000
    }
}
