package dev.cluvex.zedsecure.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.cluvex.zedsecure.MainActivity
import dev.cluvex.zedsecure.R
import dev.cluvex.zedsecure.ZedSecureApp
import dev.cluvex.zedsecure.brand.SubStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Twice a day: warns once per day when the subscription is about to run out (≤3 days or <10% data). */
class DaniExpiryWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        runCatching { check(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "dani-expiry-check"
        private const val CHANNEL_ID = "dani_subscription"
        private const val NOTIFICATION_ID = 4711
        private const val PREFS = "dani_brand_worker"
        private const val KEY_LAST = "expiry_notified_date"
        const val EXTRA_OPEN_RENEW = "dani_open_renew"

        fun schedule(ctx: Context) {
            runCatching {
                val req = PeriodicWorkRequestBuilder<DaniExpiryWorker>(12, TimeUnit.HOURS)
                    .setInitialDelay(15, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(ctx)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
            }
        }

        fun check(ctx: Context) {
            val app = ctx.applicationContext as? ZedSecureApp ?: return
            val status = SubStatus.pick(app.container.configRepository) ?: return
            if (status.level != SubStatus.Level.Critical) return
            val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_LAST, null) == today) return
            if (Build.VERSION.SDK_INT >= 33 &&
                ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) return

            val fa = Locale.getDefault().language == "fa" ||
                ctx.resources.configuration.locales.get(0)?.language == "fa"
            val title = if (fa) "اشتراک Dani VPN رو به پایان است" else "Your Dani VPN plan is running out"
            val days = status.daysLeft
            val body = when {
                status.expired -> if (fa) "اشتراک شما تمام شده است. برای تمدید بزنید." else "Your subscription has ended. Tap to renew."
                days != null && days <= 3 -> if (fa) "$days روز از اشتراک شما باقی مانده است. برای تمدید بزنید." else "$days days left on your plan. Tap to renew."
                else -> if (fa) "حجم اشتراک شما رو به اتمام است. برای تمدید بزنید." else "Your data is almost used up. Tap to renew."
            }

            val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, if (fa) "اشتراک" else "Subscription", NotificationManager.IMPORTANCE_DEFAULT),
                )
            }
            val open = Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_OPEN_RENEW, true)
            val pi = PendingIntent.getActivity(
                ctx, NOTIFICATION_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_tile_zed)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, n) }
            prefs.edit().putString(KEY_LAST, today).apply()
        }
    }
}
