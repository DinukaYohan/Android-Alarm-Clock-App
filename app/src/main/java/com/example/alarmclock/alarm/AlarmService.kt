package com.example.alarmclock.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.alarmclock.MainActivity
import com.example.alarmclock.data.AppDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlarmService : Service() {

    companion object {
        const val ACTION_START = "com.example.alarmclock.alarm.START"
        const val ACTION_STOP  = "com.example.alarmclock.alarm.STOP"

        const val EXTRA_LABEL     = "extra_label"
        const val EXTRA_ALARM_ID  = "extra_alarm_id"

        const val CHANNEL_ID = "alarm_ring_channel"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context, label: String, alarmId: Long) {
            val i = Intent(context, AlarmService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LABEL, label)
                putExtra(EXTRA_ALARM_ID, alarmId)
            }
            ContextCompat.startForegroundService(context, i)
        }

        fun stop(context: Context, alarmId: Long) {
            val i = Intent(context, AlarmService::class.java).apply {
                action = ACTION_STOP
                putExtra(EXTRA_ALARM_ID, alarmId)
            }
            context.startService(i)
        }
    }

    private var mp: MediaPlayer? = null
    private var isForeground = false
    private var currentAlarmId: Long = -1L
    private val ioScope = CoroutineScope(Dispatchers.IO)

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val label = intent.getStringExtra(EXTRA_LABEL) ?: "Alarm"
                currentAlarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)

                createChannel()
                val n = buildNotification(label, currentAlarmId)
                // Make foreground safe on all API levels
                try {
                    startForeground(NOTIFICATION_ID, n)
                    isForeground = true
                } catch (_: IllegalStateException) { /* ignore no-op */ }

                startRinging()
            }

            ACTION_STOP -> {
                val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, currentAlarmId)
                stopRinging()

                if (alarmId != -1L) {
                    // Toggle off in DB so UI switch updates immediately
                    ioScope.launch {
                        val dao = AppDatabase.getDatabase(applicationContext).alarmDao()
                        dao.setEnabled(alarmId, false)
                    }
                }

                stopForegroundCompat()
                try { stopSelf() } catch (_: Throwable) {}
            }
        }
        return START_NOT_STICKY
    }

    private fun startRinging() {
        if (mp != null) return // already playing; avoid double start

        try {
            val resId = resources.getIdentifier("alarm_tone", "raw", packageName)
            mp = if (resId != 0) {
                MediaPlayer.create(this, resId)
            } else {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(this@AlarmService, uri)
                    isLooping = true
                    prepare()
                }
            }
            mp?.isLooping = true
            try { mp?.start() } catch (_: IllegalStateException) {}
        } catch (_: Throwable) {
            // Keep service alive even if audio fails
        }
    }

    private fun stopRinging() {
        try { mp?.stop() } catch (_: Throwable) {}
        try { mp?.release() } catch (_: Throwable) {}
        mp = null
    }

    private fun stopForegroundCompat() {
        try {
            if (isForeground) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                isForeground = false
            }
        } catch (_: Throwable) { /* ignore */ }
    }

    private fun buildNotification(label: String, alarmId: Long): Notification {
        val stopIntent = Intent(this, AlarmService::class.java).apply {
            action = ACTION_STOP
            putExtra(EXTRA_ALARM_ID, alarmId)
        }
        val stopPending = PendingIntent.getService(
            this, alarmId.toInt(), stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openPending = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Alarm")
            .setContentText(label.ifBlank { "Time’s up" })
            .setContentIntent(openPending)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID, "Alarm Ringing", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                enableLights(true)
                lightColor = Color.RED
                enableVibration(true)
                description = "Foreground alarm ringing channel"
                // No channel sound; we handle sound with MediaPlayer
                setSound(null, null)
            }
            nm.createNotificationChannel(ch)
        }
    }

    override fun onDestroy() {
        stopRinging()
        stopForegroundCompat()
        super.onDestroy()
    }
}
