package com.autosilent.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                if (!SettingsStore.isEnabled(context)) {
                    AlarmScheduler.cancelAll(context)
                    return
                }
                AlarmScheduler.scheduleAll(context)
                val notifications = context.getSystemService(NotificationManager::class.java)
                if (AlarmScheduler.isWithinSilentHours(context) &&
                    notifications.isNotificationPolicyAccessGranted) {
                    context.getSystemService(AudioManager::class.java).ringerMode =
                        AudioManager.RINGER_MODE_SILENT
                }
            }
        }
    }
}
