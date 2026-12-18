package app.recalliq.offers

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.recalliq.MainActivity
import app.recalliq.domain.answer.OfferTracker
import app.recalliq.domain.answer.BillTracker
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.port.MemoryRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** Once a day, on the phone: a notification for each active offer that ends tomorrow. */
class OfferReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies { fun repository(): MemoryRepository; fun offers(): OfferStore }

    override suspend fun doWork(): Result {
        val deps = EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
        if (applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return Result.success()
        val store = deps.offers()
        val ending = OfferTracker.all(deps.repository().ofKind(ItemKind.OFFER, 2000), LocalDate.now(), store.dismissed.value)
            .filter { it.active && it.daysLeft == 1L && store.firstReminder(it.key) }
        // Bills: 3 days before, the day before and on the due date, until a payment is confirmed.
        val repo = deps.repository()
        val bills = BillTracker.all(repo.ofKind(ItemKind.BILL, 2000) + repo.ofKind(ItemKind.RECEIPT, 2000), LocalDate.now())
            .filter { it.status == BillTracker.Status.UPCOMING && it.daysLeft in setOf(3L, 1L, 0L) && store.firstReminder("${it.key}|${it.due}|${it.daysLeft}") }
        val nm = applicationContext.getSystemService(NotificationManager::class.java)
        if (bills.isNotEmpty()) {
            nm.createNotificationChannel(NotificationChannel(BILLS, "Bills due", NotificationManager.IMPORTANCE_HIGH))
            val openBills = PendingIntent.getActivity(
                applicationContext, 2, Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.OPEN_TAB, "offers"),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            bills.forEach { b ->
                nm.notify(b.key.hashCode() + 7, NotificationCompat.Builder(applicationContext, BILLS)
                    .setSmallIcon(android.R.drawable.ic_menu_today)
                    .setContentTitle("${b.biller} bill ${b.when_}")
                    .setContentText(listOfNotNull(b.amount, b.account).joinToString(" · ").ifBlank { b.summary })
                    .setContentIntent(openBills)
                    .setAutoCancel(true)
                    .build())
            }
        }
        if (ending.isEmpty()) return Result.success()
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Offers ending soon", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            applicationContext, 1, Intent(applicationContext, MainActivity::class.java).putExtra(MainActivity.OPEN_TAB, "offers"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        ending.forEach { o ->
            nm.notify(o.key.hashCode(), NotificationCompat.Builder(applicationContext, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_today)
                .setContentTitle("${o.merchant} offer ends tomorrow")
                .setContentText(listOfNotNull(o.benefit, o.code?.let { "code $it" }).joinToString(" · ").ifBlank { o.summary })
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        }
        return Result.success()
    }

    companion object {
        private const val CHANNEL = "offers"
        private const val BILLS = "bills"
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "offer-reminders", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<OfferReminderWorker>(1, TimeUnit.DAYS).build(),
            )
        }
    }
}
