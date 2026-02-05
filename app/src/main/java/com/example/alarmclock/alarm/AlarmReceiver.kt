package com.example.alarmclock.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            val label = intent.getStringExtra(EXTRA_LABEL) ?: "Alarm"
            val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, -1L)
            // Start service with the id so Stop can toggle it off
            AlarmService.start(context, label, alarmId)
        } catch (t: Throwable) {
            Log.e("AlarmReceiver", "Failed to start AlarmService", t)
        }
    }

    companion object {
        const val EXTRA_LABEL = "extra_label"
        const val EXTRA_ALARM_ID = "extra_alarm_id"
    }
}
