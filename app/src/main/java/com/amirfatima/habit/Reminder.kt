package com.amirfatima.habit

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object Reminder {
    private const val CHANNEL = "daily"

    fun schedule(ctx: Context) {
        val prefs = ctx.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE)
        val on = prefs.getBoolean("rem_on", false)
        val h = prefs.getInt("rem_h", 21)
        val m = prefs.getInt("rem_m", 0)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, ReminderReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        if (!on) return
        var next = LocalDateTime.of(LocalDate.now(), LocalTime.of(h, m))
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // One-shot, re-armed after each firing. Repeating inexact alarms can drift by hours.
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun notify(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = ctx.getSharedPreferences(AppStore.PREFS, Context.MODE_PRIVATE)
        val left = runCatching {
            val me = PersonData.fromJson(JSONObject(prefs.getString("my_data", "{}")!!))
            me.totalOn(LocalDate.now()) - me.doneCount(LocalDate.now())
        }.getOrDefault(-1)
        if (left == 0) return // everything done, no need to nag
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Daily reminder", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 1, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = if (left > 0) "$left habit${if (left == 1) "" else "s"} left for today." else "Time to check off today's habits."
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Daily check-in")
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(ctx).notify(1, n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            null -> { Reminder.notify(context); Reminder.schedule(context) }
            else -> Reminder.schedule(context) // boot, app update, clock or time zone change
        }
    }
}
