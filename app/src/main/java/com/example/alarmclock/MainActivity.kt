package com.example.alarmclock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.example.alarmclock.alarm.AlarmService
import com.example.alarmclock.data.AlarmDao
import com.example.alarmclock.data.AppDatabase
import com.example.alarmclock.ui.HomeScreen
import com.example.alarmclock.viewmodel.AlarmViewModel

class MainActivity : ComponentActivity() {

    // Simple factory to pass AlarmDao into the ViewModel
    private val vmFactory by lazy {
        object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val dao: AlarmDao = AppDatabase.getDatabase(applicationContext).alarmDao()
                @Suppress("UNCHECKED_CAST")
                return AlarmViewModel(dao) as T
            }
        }
    }
    private val alarmVm: AlarmViewModel by viewModels { vmFactory }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure the alarm notification channel exists before any receiver/service tries to use it
        createAlarmChannel()

        setContent {
            androidx.compose.material3.MaterialTheme {
                HomeScreen(viewModel = alarmVm)
            }
        }

    }

    private fun createAlarmChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                AlarmService.CHANNEL_ID,
                "Alarm Ringing",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Foreground alarm ringing channel"
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }
    }
}
