package app.recalliq

import android.app.Application
import app.recalliq.ai.LiteRtLmAnswerEngine
import app.recalliq.ai.ModelStore
import app.recalliq.data.files.FileIndexer
import app.recalliq.data.seed.SampleSeeder
import app.recalliq.index.IndexFilesWorker
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class RecalliqApp : Application() {
    @Inject lateinit var seeder: SampleSeeder
    @Inject lateinit var answerEngine: LiteRtLmAnswerEngine
    @Inject lateinit var models: ModelStore
    @Inject lateinit var fileIndexer: FileIndexer
    @Inject lateinit var textSources: app.recalliq.data.sources.TextSources

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            seeder.seedIfEmpty()
            // Carry on after the app was closed, and pick up files saved since.
            if (fileIndexer.isEnabled) IndexFilesWorker.start(this@RecalliqApp)
            app.recalliq.sources.TextSourcesWorker.start(this@RecalliqApp, textSources)
            app.recalliq.offers.OfferReminderWorker.schedule(this@RecalliqApp)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Any trim signal means Android wants memory back; the model is the biggest thing we hold.
        answerEngine.onTrimMemory()
    }
}
