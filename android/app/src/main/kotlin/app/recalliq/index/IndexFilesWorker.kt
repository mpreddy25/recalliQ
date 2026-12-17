package app.recalliq.index

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.recalliq.data.files.FileIndexer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

/** Reads new files in the background. Android stops it after about ten minutes and starts it again later. */
class IndexFilesWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun fileIndexer(): FileIndexer }

    override suspend fun doWork(): Result {
        val indexer = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).fileIndexer()
        return if (indexer.run() == FileIndexer.Outcome.TOO_HOT) Result.retry() else Result.success()
    }

    companion object {
        private const val NOW = "index-files-now"
        private const val PERIODIC = "index-files"

        fun start(context: Context) {
            val constraints = Constraints.Builder().setRequiresBatteryNotLow(true).build()
            val work = WorkManager.getInstance(context)
            work.enqueueUniqueWork(
                NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<IndexFilesWorker>().setConstraints(constraints).build(),
            )
            work.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<IndexFilesWorker>(6, TimeUnit.HOURS)
                    .setInitialDelay(6, TimeUnit.HOURS).setConstraints(constraints).build(),
            )
        }

        fun stop(context: Context) {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(NOW)
            work.cancelUniqueWork(PERIODIC)
        }
    }
}
