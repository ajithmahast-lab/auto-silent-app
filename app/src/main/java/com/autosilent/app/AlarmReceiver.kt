package com.autosilent.app
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != AlarmScheduler.ACTION_SILENT_ON && action != AlarmScheduler.ACTION_SILENT_OFF) return
        try {
            if (!SettingsStore.isEnabled(context)) return
            when (action) {
                AlarmScheduler.ACTION_SILENT_ON -> applySilentMode(context)
                AlarmScheduler.ACTION_SILENT_OFF ->
                    context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_NORMAL
            }
        } finally {
            if (SettingsStore.isEnabled(context)) AlarmScheduler.scheduleNext(context, action)
        }
    }
}
