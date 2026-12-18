package app.recalliq.sources

import android.content.Context
import android.provider.ContactsContract
import android.provider.Telephony
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.recalliq.data.sources.TextSource
import app.recalliq.data.sources.TextSources
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Reads new contacts and SMS on the phone, when they change and every 6 hours, even with the app closed. */
class TextSourcesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun textSources(): TextSources }

    override suspend fun doWork(): Result {
        val sources = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).textSources()
        sources.run()
        // A content trigger fires once, so the watcher sets up its successor.
        if (inputData.getBoolean(WATCHER, false)) watch(applicationContext, sources, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    companion object {
        private const val NOW = "text-sources-now"
        private const val PERIODIC = "text-sources"
        private const val WATCH = "text-sources-watch"
        private const val WATCHER = "watcher"

        fun start(context: Context, sources: TextSources) {
            val work = WorkManager.getInstance(context)
            if (TextSource.entries.none { sources.enabled(it) && it != TextSource.CHATS }) {
                work.cancelUniqueWork(WATCH); work.cancelUniqueWork(PERIODIC); return
            }
            work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<TextSourcesWorker>().build())
            work.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<TextSourcesWorker>(6, TimeUnit.HOURS).setInitialDelay(6, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build()).build(),
            )
            watch(context, sources, ExistingWorkPolicy.REPLACE)
        }

        /** Runs a minute after a contact changes or an SMS arrives. */
        private fun watch(context: Context, sources: TextSources, policy: ExistingWorkPolicy) {
            val c = Constraints.Builder().setTriggerContentUpdateDelay(15, TimeUnit.SECONDS).setTriggerContentMaxDelay(2, TimeUnit.MINUTES)
            if (sources.enabled(TextSource.CONTACTS)) c.addContentUriTrigger(ContactsContract.Contacts.CONTENT_URI, true)
            if (sources.enabled(TextSource.SMS)) c.addContentUriTrigger(Telephony.Sms.CONTENT_URI, true)
            WorkManager.getInstance(context).enqueueUniqueWork(
                WATCH, policy,
                OneTimeWorkRequestBuilder<TextSourcesWorker>().setInputData(workDataOf(WATCHER to true)).setConstraints(c.build()).build(),
            )
        }
    }
}
