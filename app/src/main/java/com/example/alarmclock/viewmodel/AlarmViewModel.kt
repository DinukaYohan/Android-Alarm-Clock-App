package com.example.alarmclock.viewmodel

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.core.app.TaskStackBuilder
import com.example.alarmclock.MainActivity
import com.example.alarmclock.alarm.AlarmReceiver
import com.example.alarmclock.alarm.AlarmService
import com.example.alarmclock.data.Alarm
import com.example.alarmclock.data.AlarmDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch


@Suppress("NULLABILITY_MISMATCH_BASED_ON_JAVA_ANNOTATIONS")
class AlarmViewModel(
    private val alarmDao: AlarmDao
) : ViewModel() {

    val alarms: StateFlow<List<Alarm>> = alarmDao.getAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())


    //adds a new alarm to the database and schedules it to ring at the specified time.
    fun addAlarm(context: Context, hour: Int, minute: Int, label: String = "") {
        viewModelScope.launch(Dispatchers.IO) {
            val id = alarmDao.insert(Alarm(hour = hour, minute = minute, label = label))
            scheduleAlarm(context, id, hour, minute, label)
        }
    }

    //enables or disables an alarm by updating its state in the database, then either reschedules it if turned on or cancels and stops it if turned off.
    fun toggleAlarm(context: Context, id: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            alarmDao.setEnabled(id, enabled)
            val alarm = alarms.value.firstOrNull { it.id == id }
            if (alarm != null) {
                if (enabled) {
                    // Turning ON → (re)schedule
                    scheduleAlarm(context, id, alarm.hour, alarm.minute, alarm.label)
                } else {
                    // Turning OFF → cancel alarm and stop ringing if it's currently playing
                    cancelAlarm(context, id)
                    // This will stop sound if that alarm is ringing; harmless if not ringing
                    AlarmService.stop(context, id)
                }
            }
        }
    }

    //cancels and stops a given alarm, then removes it from the database.
    fun deleteAlarm(context: Context, alarm: Alarm) {
        viewModelScope.launch(Dispatchers.IO) {
            // Ensure it won't ring anymore and stop sound if it is ringing
            cancelAlarm(context, alarm.id)
            AlarmService.stop(context, alarm.id)
            alarmDao.delete(alarm)
        }
    }


    //schedules an exact system alarm at the specified time, creating the necessary pending intents to trigger and display it
    private fun scheduleAlarm(context: Context, id: Long, hour: Int, minute: Int, label: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAtMillis = computeTriggerMillis(hour, minute)

        val firePi = pendingIntentFor(context, id, label)

        // "Show" PI (status-bar affordance) → open MainActivity
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val openPi: PendingIntent = TaskStackBuilder.create(context).run {
            addNextIntentWithParentStack(openIntent)
            getPendingIntent(
                (id * 1000L + 1L).toInt(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (!am.canScheduleExactAlarms()) {
                Log.w("AlarmVM", "Exact alarms not allowed; schedule skipped (id=$id)")
                return
            }
        }

        try {
            val info = AlarmManager.AlarmClockInfo(triggerAtMillis, openPi)
            am.setAlarmClock(info, firePi) // exact + shows status-bar icon
            Log.d("AlarmVM", "setAlarmClock at ${java.util.Date(triggerAtMillis)} (id=$id)")
        } catch (t: Throwable) {
            Log.w("AlarmVM", "setAlarmClock failed, trying exact fallback", t)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, firePi)
                    Log.d("AlarmVM", "setExactAndAllowWhileIdle at ${java.util.Date(triggerAtMillis)} (id=$id)")
                } else {
                    am.setExact(AlarmManager.RTC_WAKEUP, triggerAtMillis, firePi)
                    Log.d("AlarmVM", "setExact (API<=22) at ${java.util.Date(triggerAtMillis)} (id=$id)")
                }
            } catch (t2: Throwable) {
                Log.e("AlarmVM", "Both scheduling methods failed (id=$id)", t2)
            }
        }
    }


    //cancels a scheduled alarm and its related pending intents to ensure it no longer triggers.
    private fun cancelAlarm(context: Context, id: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pendingIntentFor(context, id, null))
        // Also cancel the “open” PI
        val openIntent = Intent(context, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            context,
            (id * 1000L + 1L).toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(openPi)
        Log.d("AlarmVM", "Canceled alarm (id=$id)")
    }

    //creates a unique PendingIntent for an alarm broadcast, embedding its ID and optional label for identification when triggered
    private fun pendingIntentFor(context: Context, id: Long, label: String?): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            putExtra(AlarmReceiver.EXTRA_ALARM_ID, id)
            if (label != null) putExtra(AlarmReceiver.EXTRA_LABEL, label)
        }
        return PendingIntent.getBroadcast(
            context,
            id.toInt(), // stable per-alarm request code
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    //calculates the exact future time in milliseconds when an alarm should trigger, scheduling it for today or the next day if the time has already passed.
    private fun computeTriggerMillis(hour: Int, minute: Int): Long {
        val now = java.util.Calendar.getInstance()
        if (hour == now.get(java.util.Calendar.HOUR_OF_DAY) &&
            minute == now.get(java.util.Calendar.MINUTE)
        ) {
            val soon = (now.clone() as java.util.Calendar).apply {
                add(java.util.Calendar.SECOND, 2)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            return soon.timeInMillis
        }
        val target = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.MILLISECOND, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
            set(java.util.Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        }
        if (target.timeInMillis <= now.timeInMillis) {
            target.add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        return target.timeInMillis
    }
}
