package com.autosilent.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != AlarmScheduler.ACTION_SILENT_ON &&
            action != AlarmScheduler.ACTION_SILENT_OFF) return
        try {
            if (!SettingsStore.isEnabled(context)) return
            val notifications = context.getSystemService(NotificationManager::class.java)
            if (!notifications.isNotificationPolicyAccessGranted) return
            val audio = context.getSystemService(AudioManager::class.java)
            when (action) {
                AlarmScheduler.ACTION_SILENT_ON ->
                    audio.ringerMode = AudioManager.RINGER_MODE_SILENT
                AlarmScheduler.ACTION_SILENT_OFF ->
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            }
        } finally {
            if (SettingsStore.isEnabled(context)) AlarmScheduler.scheduleNext(context, action)
        }
    }
}
