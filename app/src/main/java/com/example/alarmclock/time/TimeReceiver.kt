package com.example.alarmclock.time

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TimeReceiver(
    private val onTick: (String) -> Unit
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_TIME_TICK,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                onTick(formatNow12())
            }
        }
    }
}

@SuppressLint("DefaultLocale")
private fun formatNow12(): String {
    val cal = java.util.Calendar.getInstance()
    var h = cal.get(java.util.Calendar.HOUR)
    if (h == 0) h = 12
    val m = cal.get(java.util.Calendar.MINUTE)
    val s = cal.get(java.util.Calendar.SECOND)
    val amPm = if (cal.get(java.util.Calendar.AM_PM) == java.util.Calendar.AM) "AM" else "PM"
    return String.format("%02d:%02d:%02d %s", h, m, s, amPm)
}
