package com.autosilent.app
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
                if (AlarmScheduler.isWithinSilentHours(context)) applySilentMode(context)
                else context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_NORMAL
            }
        }
    }
}
