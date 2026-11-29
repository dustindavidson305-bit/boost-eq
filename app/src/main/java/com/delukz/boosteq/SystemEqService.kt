package com.delukz.boosteq

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.IBinder
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * System-wide mode: attaches Equalizer + LoudnessEnhancer + BassBoost to the
 * global audio session (session 0) so other apps' output is shaped too.
 * The device EQ decides how many bands exist; the 15 UI bands are mapped onto
 * them by nearest center frequency. Some apps use their own audio session and
 * ignore session 0 — that is an Android platform limit, not something an app
 * can override without root.
 */
class SystemEqService : Service() {

    private var equalizer: Equalizer? = null
    private var loudness: LoudnessEnhancer? = null
    private var bassBoost: BassBoost? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_APPLY -> {
                applySettings()
                return START_STICKY
            }
            else -> {
                startForegroundCompat()
                attachEffects()
                applySettings()
                return START_STICKY
            }
        }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "System-wide EQ", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, SystemEqService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Boost EQ — system-wide mode on")
            .setContentText("EQ and boost are applied to other apps where the device allows it.")
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentIntent(openApp)
            .addAction(Notification.Action.Builder(null, "Turn off", stopIntent).build())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun attachEffects() {
        if (equalizer == null) {
            equalizer = try {
                Equalizer(0, GLOBAL_SESSION).apply { enabled = true }
            } catch (e: Exception) {
                null
            }
        }
        if (loudness == null) {
            loudness = try {
                LoudnessEnhancer(GLOBAL_SESSION).apply { enabled = true }
            } catch (e: Exception) {
                null
            }
        }
        if (bassBoost == null) {
            bassBoost = try {
                BassBoost(0, GLOBAL_SESSION).apply { enabled = true }
            } catch (e: Exception) {
                null
            }
        }
        val bands = try {
            equalizer?.numberOfBands?.toInt() ?: 0
        } catch (e: Exception) {
            0
        }
        deviceBandCount = bands
    }

    /** Map the 15 UI bands onto the device EQ bands and push preamp to LoudnessEnhancer. */
    fun applySettings() {
        val store = EqStore(this)
        store.loadState()
        val eq = equalizer ?: return
        try {
            val numBands = eq.numberOfBands.toInt()
            val range = eq.bandLevelRange // [min, max] in millibels
            val minLevel = range[0].toInt()
            val maxLevel = range[1].toInt()
            for (band in 0 until numBands) {
                val centerHz = eq.getCenterFreq(band.toShort()) / 1000 // milliHz -> Hz
                val uiBand = nearestUiBand(centerHz)
                val levelMb = (EqState.bandGainsDb[uiBand] * 100).roundToInt()
                    .coerceIn(minLevel, maxLevel)
                eq.setBandLevel(band.toShort(), levelMb.toShort())
            }
            eq.enabled = EqState.eqEnabled
        } catch (e: Exception) {
            // Device EQ refused a setting; keep the service alive with what stuck.
        }
        try {
            loudness?.setTargetGain((EqState.preampDb * 100).roundToInt())
            loudness?.enabled = EqState.eqEnabled && EqState.preampDb > 0f
        } catch (e: Exception) {
            // LoudnessEnhancer unsupported on this device/session.
        }
        try {
            val lowAvg = (EqState.bandGainsDb[0] + EqState.bandGainsDb[1] + EqState.bandGainsDb[2]) / 3f
            val strength = ((lowAvg / EqState.MAX_DB) * 1000).roundToInt().coerceIn(0, 1000)
            bassBoost?.setStrength(strength.toShort())
            bassBoost?.enabled = EqState.eqEnabled && strength > 0
        } catch (e: Exception) {
            // BassBoost unsupported on this device/session.
        }
    }

    private fun nearestUiBand(freqHz: Int): Int {
        var best = 0
        var bestDiff = Int.MAX_VALUE
        for (i in EqState.FREQUENCIES_HZ.indices) {
            val diff = abs(EqState.FREQUENCIES_HZ[i] - freqHz)
            if (diff < bestDiff) {
                bestDiff = diff
                best = i
            }
        }
        return best
    }

    override fun onDestroy() {
        try { equalizer?.release() } catch (e: Exception) { }
        try { loudness?.release() } catch (e: Exception) { }
        try { bassBoost?.release() } catch (e: Exception) { }
        equalizer = null
        loudness = null
        bassBoost = null
        deviceBandCount = 0
        super.onDestroy()
    }

    companion object {
        const val ACTION_APPLY = "com.delukz.boosteq.APPLY"
        const val ACTION_STOP = "com.delukz.boosteq.STOP"
        private const val CHANNEL_ID = "system_eq"
        private const val NOTIF_ID = 42
        private const val GLOBAL_SESSION = 0

        /** Number of bands the device EQ exposed on the last attach (0 = unknown/off). */
        @Volatile
        var deviceBandCount: Int = 0
    }
}
