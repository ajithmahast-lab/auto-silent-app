package com.autosilent.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.Calendar

object AlarmScheduler {
    const val ACTION_SILENT_ON = "com.autosilent.app.ACTION_SILENT_ON"
    const val ACTION_SILENT_OFF = "com.autosilent.app.ACTION_SILENT_OFF"
    private const val REQUEST_SILENT_ON = 900
    private const val REQUEST_SILENT_OFF = 600

    fun canScheduleExactAlarms(context: Context): Boolean {
        val manager = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || manager.canScheduleExactAlarms()
    }

    fun scheduleAll(context: Context): Boolean {
        if (!SettingsStore.isEnabled(context)) {
            cancelAll(context)
            return true
        }
        if (!canScheduleExactAlarms(context)) return false
        scheduleNext(context, ACTION_SILENT_ON)
        scheduleNext(context, ACTION_SILENT_OFF)
        return true
    }

    fun cancelAll(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java)
        listOf(ACTION_SILENT_ON, ACTION_SILENT_OFF).forEach { action ->
            val pending = pendingIntent(context, action)
            manager.cancel(pending)
            pending.cancel()
        }
    }

    fun scheduleNext(context: Context, action: String) {
        if (action != ACTION_SILENT_ON && action != ACTION_SILENT_OFF) return
        if (!SettingsStore.isEnabled(context) || !canScheduleExactAlarms(context)) return
        val manager = context.getSystemService(AlarmManager::class.java)
        val (hour, minute) = if (action == ACTION_SILENT_ON) {
            SettingsStore.startHour(context) to SettingsStore.startMinute(context)
        } else {
            SettingsStore.endHour(context) to SettingsStore.endMinute(context)
        }
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!target.after(Calendar.getInstance())) target.add(Calendar.DAY_OF_YEAR, 1)
        manager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, target.timeInMillis, pendingIntent(context, action)
        )
    }

    fun isWithinSilentHours(context: Context): Boolean {
        if (!SettingsStore.isEnabled(context)) return false
        val start = SettingsStore.startHour(context) * 60 + SettingsStore.startMinute(context)
        val end = SettingsStore.endHour(context) * 60 + SettingsStore.endMinute(context)
        val now = Calendar.getInstance()
        val current = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        if (start == end) return false
        return if (start > end) current >= start || current < end
        else current >= start && current < end
    }

    private fun pendingIntent(context: Context, action: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            if (action == ACTION_SILENT_ON) REQUEST_SILENT_ON else REQUEST_SILENT_OFF,
            Intent(context, AlarmReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
}
