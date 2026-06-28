package com.terin.gatepulse

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.terin.gatepulse.data.AppDatabase

class GatePulseApplication : Application() {
    val database by lazy { AppDatabase.create(this) }

    override fun onCreate() {
        super.onCreate()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    ANALYSIS_CHANNEL_ID,
                    getString(com.terin.gatepulse.R.string.analysis_channel),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    companion object {
        const val ANALYSIS_CHANNEL_ID = "analysis"
    }
}
