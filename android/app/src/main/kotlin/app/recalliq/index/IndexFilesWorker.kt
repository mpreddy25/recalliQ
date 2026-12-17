package app.recalliq.index

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.provider.MediaStore
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.recalliq.MainActivity
import app.recalliq.data.files.FileIndexer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/**
 * Reads new files in the background. A long run becomes a foreground service with a quiet
 * notification, so closing the app does not stop it. If the phone kills it anyway, WorkManager
 * starts it again and [FileIndexer] carries on from the last file.
 */
class IndexFilesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun fileIndexer(): FileIndexer }

    override suspend fun doWork(): Result {
        val indexer = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).fileIndexer()
        val outcome = indexer.run { done, total -> if (total > QUIET_LIMIT) showProgress(done, total) }
        if (outcome == FileIndexer.Outcome.TOO_HOT || outcome == FileIndexer.Outcome.STORAGE_NOT_READY) return Result.retry()
        // A content trigger fires once, so the watcher sets up its successor.
        if (inputData.getBoolean(WATCHER, false)) watch(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private suspend fun showProgress(done: Int, total: Int) {
        val notifications = applicationContext.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "File indexing", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_search)
            .setContentTitle("Indexing your files")
            .setContentText("$done of $total, on this phone only")
            .setProgress(total, done, false)
            .setContentIntent(open)
            .setOngoing(true)
            .setSilent(true)
            .build()
        try {
            setForeground(ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC))
        } catch (e: IllegalStateException) {
            // Android does not allow this when the app is in the background. The run goes on as normal work.
            Log.i("IndexFilesWorker", "no foreground service: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        private const val NOW = "index-files-now"
        private const val PERIODIC = "index-files"
        private const val WATCH = "index-files-watch"
        private const val WATCHER = "watcher"
        private const val CHANNEL = "indexing"
        private const val NOTIFICATION_ID = 1
        /** Runs this small finish in seconds and need no notification. */
        private const val QUIET_LIMIT = 50

        private fun constraints() = Constraints.Builder().setRequiresBatteryNotLow(true)

        /** Safe to call at any time: work that is already queued or running is left alone. */
        fun start(context: Context) {
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(
                NOW, ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<IndexFilesWorker>()
                    .setConstraints(constraints().build())
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                    .build(),
            )
            watch(context, ExistingWorkPolicy.KEEP)
            // Safety net for files that Android's media index never reports.
            work.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<IndexFilesWorker>(6, TimeUnit.HOURS)
                    .setInitialDelay(6, TimeUnit.HOURS).setConstraints(constraints().build()).build(),
            )
        }

        /** Waits for any app to save a file, then runs, even when ReCalliQ is closed. */
        private fun watch(context: Context, policy: ExistingWorkPolicy) {
            val onNewFile = constraints()
                .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
                .addContentUriTrigger(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true)
                .setTriggerContentUpdateDelay(10, TimeUnit.SECONDS)
                .setTriggerContentMaxDelay(60, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WATCH, policy,
                OneTimeWorkRequestBuilder<IndexFilesWorker>().setInputData(workDataOf(WATCHER to true)).setConstraints(onNewFile).build(),
            )
        }

        fun stop(context: Context) {
            val work = WorkManager.getInstance(context)
            listOf(NOW, WATCH, PERIODIC).forEach { work.cancelUniqueWork(it) }
        }
    }
}
