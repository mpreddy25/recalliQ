package app.recalliq.ai

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads one catalog model. The only code in the app that uses the network, and it runs only
 * when the user taps Download. An interrupted download resumes from its .part file.
 */
class ModelDownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun modelStore(): ModelStore }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val model = ModelCatalog.models.firstOrNull { it.id == inputData.getString(MODEL) } ?: return@withContext failed("Unknown model.")
        val store = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java).modelStore()
        if (store.isInstalled(model)) return@withContext Result.success()
        val part = store.partFile(model)
        if (part.length() > model.sizeBytes) part.delete()
        if (part.parentFile!!.usableSpace < model.sizeBytes - part.length() + SPARE_BYTES) {
            return@withContext failed("Not enough free space on the phone.")
        }
        try {
            if (part.length() < model.sizeBytes) download(model, part)
        } catch (e: IOException) {
            return@withContext if (runAttemptCount < MAX_RETRIES) Result.retry() else failed("Download stopped: ${e.message}")
        }
        if (part.length() != model.sizeBytes || sha256(part) != model.sha256) {
            part.delete()
            return@withContext failed("The downloaded file was damaged. Please try again.")
        }
        if (store.install(model)) Result.success() else failed("Could not save the model.")
    }

    private suspend fun download(model: CatalogModel, part: File) {
        val connection = open(model.url, from = part.length())
        try {
            // 200 instead of 206 means the server ignored the range and is sending the whole file.
            val append = connection.responseCode == HttpURLConnection.HTTP_PARTIAL
            var done = if (append) part.length() else 0L
            var reported = 0L
            connection.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(1 shl 16)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (done > model.sizeBytes) throw IOException("the file is larger than expected")
                        if (done - reported >= PROGRESS_STEP) {
                            setProgress(workDataOf(BYTES to done))
                            reported = done
                        }
                    }
                }
            }
            if (done < model.sizeBytes) throw IOException("the connection closed early")
        } finally {
            connection.disconnect()
        }
    }

    /** Follows redirects by hand so that every hop is checked against the allowed hosts. */
    private fun open(start: String, from: Long): HttpURLConnection {
        var url = URL(start)
        repeat(MAX_REDIRECTS) {
            if (url.protocol != "https" || !ModelCatalog.isAllowedHost(url.host)) throw IOException("unexpected server ${url.host}")
            val connection = url.openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            // Replaces Android's default, which names the phone model and build.
            connection.setRequestProperty("User-Agent", "ReCalliQ")
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_PARTIAL -> return connection
                301, 302, 303, 307, 308 -> {
                    url = URL(url, connection.getHeaderField("Location") ?: throw IOException("empty redirect"))
                    connection.disconnect()
                }
                else -> {
                    connection.disconnect()
                    throw IOException("server answered $code")
                }
            }
        }
        throw IOException("too many redirects")
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun failed(message: String) = Result.failure(workDataOf(ERROR to message))

    /** What the Privacy screen shows for a model that is not installed yet. */
    sealed interface State {
        data object Idle : State
        data object Waiting : State
        data class Running(val bytes: Long) : State
        data class Failed(val message: String) : State
    }

    companion object {
        private const val MODEL = "model"
        private const val BYTES = "bytes"
        private const val ERROR = "error"
        private const val TIMEOUT_MS = 30_000
        private const val MAX_REDIRECTS = 5
        private const val MAX_RETRIES = 10
        private const val PROGRESS_STEP = 4L * DeviceProfile.MB
        private const val SPARE_BYTES = 500L * DeviceProfile.MB

        private fun workName(model: CatalogModel) = "model-${model.id}"

        fun start(context: Context, model: CatalogModel, useMobileData: Boolean) {
            val network = if (useMobileData) NetworkType.CONNECTED else NetworkType.UNMETERED
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(model), ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<ModelDownloadWorker>()
                    .setInputData(workDataOf(MODEL to model.id))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
                    .build(),
            )
        }

        /** Keeps the .part file, so a later download carries on from there. */
        fun cancel(context: Context, model: CatalogModel) {
            WorkManager.getInstance(context).cancelUniqueWork(workName(model))
        }

        fun observe(context: Context, model: CatalogModel): Flow<State> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(workName(model)).map { infos ->
                val info = infos.lastOrNull()
                when (info?.state) {
                    WorkInfo.State.RUNNING -> State.Running(info.progress.getLong(BYTES, 0))
                    WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> State.Waiting
                    WorkInfo.State.FAILED -> State.Failed(info.outputData.getString(ERROR) ?: "Download failed.")
                    else -> State.Idle
                }
            }
    }
}
