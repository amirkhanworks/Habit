package com.amirfatima.habit

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/**
 * Notifications about the partner: nudges and cheers they send, and when they finish all of today's habits.
 * There is no push server (free Firebase), so the app checks when it syncs and every ~15 minutes in the background.
 */
object PartnerAlerts {
    private const val CHANNEL = "partner"
    private const val WORK = "partner-check"

    /** Decides what to show for a freshly pulled partner record. Pure, so it can be unit tested. */
    data class Decision(val messages: List<String>, val seenNudgeAt: Long, val doneDay: String)

    fun decide(
        partner: PersonData, partnerName: String, me: PersonData?, today: LocalDate,
        seenNudgeAt: Long, doneDay: String,
    ): Decision {
        val out = mutableListOf<String>()
        var seen = seenNudgeAt
        val fresh = partner.nudges.filter { it.at > seenNudgeAt }
        if (seenNudgeAt > 0) {
            // Only the newest one: three nudges in a row shouldn't make three notifications.
            fresh.maxByOrNull { it.at }?.let { n ->
                val left = me?.let { it.totalOn(today) - it.doneCount(today) } ?: -1
                out += if (n.kind == "cheer") {
                    "$partnerName cheered you on 👏"
                } else when {
                    left > 0 -> "$partnerName nudged you 👋 $left habit${if (left == 1) "" else "s"} left today."
                    else -> "$partnerName nudged you 👋"
                }
            }
        }
        if (fresh.isNotEmpty()) seen = fresh.maxOf { it.at }
        if (seen == 0L) seen = maxOf(1L, partner.nudges.maxOfOrNull { it.at } ?: 1L)

        var day = doneDay
        val total = partner.totalOn(today)
        if (total > 0 && partner.doneCount(today) == total && doneDay != today.toString()) {
            out += "$partnerName finished all of today's habits 🎉 Send a cheer?"
            day = today.toString()
        }
        return Decision(out, seen, day)
    }

    /** Checks a pulled partner record and shows any new notifications. Synchronized so the app and the background check never both show one. */
    @Synchronized
    fun check(
        ctx: Context, partner: PersonData,
        prefs: android.content.SharedPreferences = ctx.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE),
    ) {
        val name = partner.name.ifBlank {
            val me = prefs.getString("me", null)
            AppStore.PEOPLE.firstOrNull { it.first != me }?.second ?: "Your partner"
        }
        val me = prefs.getString("my_data", null)?.let { runCatching { PersonData.fromJson(JSONObject(it)) }.getOrNull() }
        val d = decide(partner, name, me, LocalDate.now(), prefs.getLong("seen_nudge_at", 0), prefs.getString("partner_done_day", "") ?: "")
        prefs.edit().putLong("seen_nudge_at", d.seenNudgeAt).putString("partner_done_day", d.doneDay).commit()
        d.messages.forEachIndexed { i, m -> show(ctx, 100 + i, m) }
    }

    private fun show(ctx: Context, id: Int, text: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Nudges and cheers", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 2, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Famir Habits")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(id, n)
    }

    fun startBackgroundChecks(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<PartnerWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun stopBackgroundChecks(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }
}

/** Background check for nudges, cheers and the partner finishing their day. */
class PartnerWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE)
        val household = prefs.getString("household", "") ?: ""
        val me = prefs.getString("me", null)
        if (household.length < 20 || me == null) return@withContext Result.success()
        val sync = Sync(prefs)
        if (!sync.enabled) return@withContext Result.success()
        sync.household = household
        val partnerKey = AppStore.PEOPLE.first { it.first != me }.first
        try {
            val p = sync.pull(partnerKey) ?: return@withContext Result.success()
            prefs.edit().putString("partner_data", p.toJson().toString()).apply()
            PartnerAlerts.check(applicationContext, p)
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
