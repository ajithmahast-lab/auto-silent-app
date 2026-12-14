package com.autosilent.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Handler
import android.os.Looper

/**
 * Direct emergency ringtone playback. Telecom does not restart its ringtone
 * when ringerMode changes after an incoming call has entered RINGING.
 */
object EmergencyRinger {
    private const val SAFETY_TIMEOUT_MS = 45_000L
    private val handler = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var safetyStop: Runnable? = null
    private var savedAlarmVolume: Int? = null
    private var savedRingerMode: Int? = null

    @Synchronized
    fun startRinging(context: Context) {
        val app = context.applicationContext
        stopRingingInternal(app, restoreAudio = true)
        val audio = app.getSystemService(AudioManager::class.java)
        if (savedAlarmVolume == null) {
            savedAlarmVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
            savedRingerMode = audio.ringerMode
        }
        try {
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            audio.setStreamVolume(AudioManager.STREAM_RING, audio.getStreamMaxVolume(AudioManager.STREAM_RING), 0)
            val alarmMax = audio.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audio.setStreamVolume(AudioManager.STREAM_ALARM, (alarmMax * 85) / 100, 0)

            val ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            val alarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val started = playUri(app, ringtone) ||
                (alarm != null && alarm != ringtone && playUri(app, alarm))
            if (!started) {
                stopRingingInternal(app, restoreAudio = true)
                return
            }
            val stop = Runnable { stopRinging(app) }
            safetyStop = stop
            handler.postDelayed(stop, SAFETY_TIMEOUT_MS)
        } catch (_: Exception) {
            stopRingingInternal(app, restoreAudio = true)
        }
    }

    @Synchronized
    fun stopRinging(context: Context) {
        stopRingingInternal(context.applicationContext, restoreAudio = true)
    }

    private fun playUri(context: Context, uri: Uri?): Boolean {
        if (uri == null) return false
        val candidate = MediaPlayer()
        return try {
            candidate.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            candidate.isLooping = true
            candidate.setDataSource(context, uri)
            candidate.prepare()
            candidate.start()
            player = candidate
            true
        } catch (_: Exception) {
            try { candidate.release() } catch (_: Exception) { }
            false
        }
    }

    private fun stopRingingInternal(context: Context, restoreAudio: Boolean) {
        safetyStop?.let(handler::removeCallbacks)
        safetyStop = null
        val current = player
        player = null
        if (current != null) {
            try { if (current.isPlaying) current.stop() } catch (_: Exception) { }
            try { current.release() } catch (_: Exception) { }
        }
        if (restoreAudio) {
            val audio = context.getSystemService(AudioManager::class.java)
            savedAlarmVolume?.let {
                try { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } catch (_: Exception) { }
            }
            savedRingerMode?.let {
                try { audio.ringerMode = it } catch (_: Exception) { }
            }
            savedAlarmVolume = null
            savedRingerMode = null
        }
    }
}
