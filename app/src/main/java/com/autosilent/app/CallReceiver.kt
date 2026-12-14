package com.autosilent.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.telephony.TelephonyManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        when (intent.getStringExtra(TelephonyManager.EXTRA_STATE)) {
            TelephonyManager.EXTRA_STATE_OFFHOOK -> EmergencyRinger.stopRinging(context)
            TelephonyManager.EXTRA_STATE_IDLE -> {
                EmergencyRinger.stopRinging(context)
                if (SettingsStore.wasUnmutedForCall(context)) {
                    SettingsStore.setWasUnmutedForCall(context, false)
                    if (SettingsStore.isEnabled(context) && AlarmScheduler.isWithinSilentHours(context)) {
                        applySilentMode(context)
                    }
                }
                SettingsStore.clearActiveCall(context)
            }
            TelephonyManager.EXTRA_STATE_RINGING -> handleRinging(context, intent)
        }
    }

    private fun handleRinging(context: Context, intent: Intent) {
        val rawNumber = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        // Android may first send RINGING without a number, then repeat with the number.
        if (rawNumber.isNullOrBlank()) return
        val digits = rawNumber.filter { it.isDigit() }.takeLast(10)
        if (digits.isEmpty()) return

        val now = System.currentTimeMillis()
        if (SettingsStore.activeCallDigits(context) == digits &&
            now - SettingsStore.activeCallStartMs(context) < DUPLICATE_RINGING_WINDOW_MS) return
        SettingsStore.setActiveCall(context, digits, now)

        if (!SettingsStore.isEnabled(context)) return
        val audio = context.getSystemService(AudioManager::class.java)
        val withinHours = AlarmScheduler.isWithinSilentHours(context)
        val alreadySilentOrVibrating = audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE ||
            audio.ringerMode == AudioManager.RINGER_MODE_SILENT
        if (!withinHours && !alreadySilentOrVibrating) {
            SettingsStore.setLastCallDebug(context, diagnostic(now, digits, "Call detected (normal mode)"))
            return
        }

        val isVip = SettingsStore.isVipNumber(context, rawNumber)
        val callCount = if (isVip) 0
            else SettingsStore.recordIncomingCallAndGetCount(context, digits, now)
        val repeatEnabled = SettingsStore.isRepeatCallBreakthrough(context)

        SettingsStore.setLastCaller(context, digits, now)
        val shouldRingForRepeat = !isVip && repeatEnabled && callCount >= 3
        val reason = when {
            isVip -> "VIP match -> Ringing"
            shouldRingForRepeat -> "Call #$callCount (repeat) -> Ringing"
            else -> "Call #$callCount/3 (kept silent)"
        }
        SettingsStore.setLastCallDebug(context, diagnostic(now, digits, reason))
        if (isVip || shouldRingForRepeat) {
            SettingsStore.setWasUnmutedForCall(context, true)
            EmergencyRinger.startRinging(context)
        }
    }

    private fun diagnostic(now: Long, digits: String, reason: String): String {
        val time = SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date(now))
        return "$time • ****${digits.takeLast(4)} • $reason"
    }

    companion object {
        private const val DUPLICATE_RINGING_WINDOW_MS = 15_000L
    }
}
