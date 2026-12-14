package com.autosilent.app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.telephony.TelephonyManager

class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        val settingsEnabled = SettingsStore.isEnabled(context)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val audio = context.getSystemService(AudioManager::class.java)

        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> {
                val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                    ?.takeIf { it.isNotBlank() } ?: return
                if (!settingsEnabled || !AlarmScheduler.isWithinSilentHours(context) ||
                    !notifications.isNotificationPolicyAccessGranted) return

                val now = System.currentTimeMillis()
                val digits = SettingsStore.normalizeNumber(number)
                val repeated = SettingsStore.isRepeatCallBreakthrough(context) &&
                    digits.isNotEmpty() &&
                    digits == SettingsStore.lastCallerDigits(context) &&
                    now - SettingsStore.lastCallTimeMs(context) in 0L..180_000L
                val vip = SettingsStore.isVipNumber(context, number)

                SettingsStore.setLastCaller(context, digits, now)
                if (vip || repeated) {
                    SettingsStore.setWasUnmutedForCall(context, true)
                    audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    audio.setStreamVolume(
                        AudioManager.STREAM_RING,
                        audio.getStreamMaxVolume(AudioManager.STREAM_RING),
                        0
                    )
                }
            }

            TelephonyManager.EXTRA_STATE_IDLE -> {
                if (SettingsStore.wasUnmutedForCall(context)) {
                    SettingsStore.setWasUnmutedForCall(context, false)
                    if (SettingsStore.isEnabled(context) &&
                        AlarmScheduler.isWithinSilentHours(context) &&
                        notifications.isNotificationPolicyAccessGranted) {
                        audio.ringerMode = AudioManager.RINGER_MODE_SILENT
                    }
                }
            }
        }
    }
}
