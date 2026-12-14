package com.autosilent.app

import android.content.Context
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONObject

object SettingsStore {
    private const val PREFS = "auto_silent_settings"
    private const val KEY_ENABLED = "is_enabled"
    private const val KEY_START_HOUR = "start_hour"
    private const val KEY_START_MINUTE = "start_minute"
    private const val KEY_END_HOUR = "end_hour"
    private const val KEY_END_MINUTE = "end_minute"
    private const val KEY_REPEAT = "repeat_call_breakthrough"
    private const val KEY_VIPS = "vip_contacts"
    private const val KEY_WAS_UNMUTED = "was_unmuted_for_call"
    private const val KEY_LAST_CALLER = "last_caller_digits"
    private const val KEY_LAST_CALL_TIME = "last_call_time_ms"
    private const val KEY_NO_DND_VIBRATE = "no_dnd_vibrate_mode"
    private const val KEY_LAST_CALL_DEBUG = "last_call_debug"
    private const val KEY_ACTIVE_CALL_DIGITS = "active_call_digits"
    private const val KEY_ACTIVE_CALL_START = "active_call_start_ms"
    private const val KEY_RECENT_INCOMING_CALLS = "recent_incoming_calls"
    private const val REPEAT_CALL_WINDOW_MS = 300_000L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    fun noDndVibrateMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NO_DND_VIBRATE, true)

    fun setNoDndVibrateMode(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_NO_DND_VIBRATE, value).apply()
    }

    fun lastCallDebug(context: Context): String =
        prefs(context).getString(KEY_LAST_CALL_DEBUG, "") ?: ""

    fun setLastCallDebug(context: Context, value: String) {
        prefs(context).edit().putString(KEY_LAST_CALL_DEBUG, value).apply()
    }

    fun activeCallDigits(context: Context): String =
        prefs(context).getString(KEY_ACTIVE_CALL_DIGITS, "") ?: ""

    fun activeCallStartMs(context: Context): Long =
        prefs(context).getLong(KEY_ACTIVE_CALL_START, 0L)

    fun setActiveCall(context: Context, digits: String, startedAtMs: Long) {
        prefs(context).edit()
            .putString(KEY_ACTIVE_CALL_DIGITS, digits)
            .putLong(KEY_ACTIVE_CALL_START, startedAtMs)
            .apply()
    }

    fun clearActiveCall(context: Context) {
        prefs(context).edit()
            .remove(KEY_ACTIVE_CALL_DIGITS)
            .remove(KEY_ACTIVE_CALL_START)
            .apply()
    }
    fun setEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    fun startHour(context: Context): Int = prefs(context).getInt(KEY_START_HOUR, 21)
    fun startMinute(context: Context): Int = prefs(context).getInt(KEY_START_MINUTE, 0)
    fun endHour(context: Context): Int = prefs(context).getInt(KEY_END_HOUR, 6)
    fun endMinute(context: Context): Int = prefs(context).getInt(KEY_END_MINUTE, 0)

    fun setStartTime(context: Context, hour: Int, minute: Int) {
        prefs(context).edit()
            .putInt(KEY_START_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_START_MINUTE, minute.coerceIn(0, 59)).apply()
    }

    fun setEndTime(context: Context, hour: Int, minute: Int) {
        prefs(context).edit()
            .putInt(KEY_END_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_END_MINUTE, minute.coerceIn(0, 59)).apply()
    }

    fun isRepeatCallBreakthrough(context: Context): Boolean =
        prefs(context).getBoolean(KEY_REPEAT, true)

    fun setRepeatCallBreakthrough(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_REPEAT, value).apply()
    }

    fun vipContacts(context: Context): List<Pair<String, String>> {
        val raw = prefs(context).getString(KEY_VIPS, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    val phone = item.optString("phone").trim()
                    if (phone.isNotEmpty()) add(name to phone)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addVipContact(context: Context, name: String, phone: String) {
        val cleanPhone = phone.trim()
        if (cleanPhone.isEmpty()) return
        val entries = vipContacts(context).filterNot {
            normalizeNumber(it.second) == normalizeNumber(cleanPhone)
        }.toMutableList()
        entries.add((name.trim().ifEmpty { cleanPhone }) to cleanPhone)
        saveVipContacts(context, entries)
    }

    fun removeVipContact(context: Context, phone: String) {
        val target = normalizeNumber(phone)
        saveVipContacts(context, vipContacts(context).filter {
            normalizeNumber(it.second) != target
        })
    }

    fun isVipNumber(context: Context, incomingPhone: String): Boolean {
        val incoming = normalizeNumber(incomingPhone)
        if (incoming.isEmpty()) return false
        return vipContacts(context).any { normalizeNumber(it.second) == incoming }
    }

    fun normalizeNumber(number: String): String =
        number.filter { it.isDigit() }.takeLast(10)

    private fun saveVipContacts(context: Context, contacts: List<Pair<String, String>>) {
        val array = JSONArray()
        contacts.forEach { (name, phone) ->
            array.put(JSONObject().put("name", name).put("phone", phone))
        }
        prefs(context).edit().putString(KEY_VIPS, array.toString()).apply()
    }

    fun wasUnmutedForCall(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WAS_UNMUTED, false)

    fun setWasUnmutedForCall(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_WAS_UNMUTED, value).apply()
    }

    fun lastCallerDigits(context: Context): String =
        prefs(context).getString(KEY_LAST_CALLER, "") ?: ""

    fun lastCallTimeMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_CALL_TIME, 0L)

    fun setLastCaller(context: Context, digits: String, timeMs: Long) {
        prefs(context).edit()
            .putString(KEY_LAST_CALLER, digits)
            .putLong(KEY_LAST_CALL_TIME, timeMs)
            .apply()
    }

    @Synchronized
    fun recordIncomingCallAndGetCount(context: Context, digits: String, nowMs: Long): Int {
        val normalizedDigits = normalizeNumber(digits)
        if (normalizedDigits.isEmpty()) return 0

        val preferences = prefs(context)
        val recentCalls = try {
            JSONObject(preferences.getString(KEY_RECENT_INCOMING_CALLS, "{}") ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
        val cutoff = nowMs - REPEAT_CALL_WINDOW_MS

        val callerKeys = recentCalls.keys()
        while (callerKeys.hasNext()) {
            val caller = callerKeys.next()
            val stored = recentCalls.optJSONArray(caller) ?: JSONArray()
            val retained = JSONArray()
            for (index in 0 until stored.length()) {
                val timestamp = stored.optLong(index, Long.MIN_VALUE)
                if (timestamp >= cutoff) retained.put(timestamp)
            }
            if (retained.length() == 0) callerKeys.remove()
            else recentCalls.put(caller, retained)
        }

        val callerCalls = recentCalls.optJSONArray(normalizedDigits) ?: JSONArray()
        callerCalls.put(nowMs)
        recentCalls.put(normalizedDigits, callerCalls)
        preferences.edit().putString(KEY_RECENT_INCOMING_CALLS, recentCalls.toString()).apply()
        return callerCalls.length()
    }
}

/** Apply scheduled silence without changing Android Do Not Disturb policy. */
fun applySilentMode(context: Context) {
    val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    audio.ringerMode = if (SettingsStore.noDndVibrateMode(context)) {
        AudioManager.RINGER_MODE_VIBRATE
    } else {
        AudioManager.RINGER_MODE_SILENT
    }
}
