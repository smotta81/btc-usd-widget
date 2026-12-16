package com.example.btcusdwidget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf

class BitcoinRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BitcoinWidgetProvider::class.java))
            ids.forEach { BitcoinWidgetProvider.scheduleUpdates(context, it, true) }
            return
        }

        val widgetId = intent.getIntExtra(
            BitcoinWidgetProvider.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        // Schedule the next alarm immediately, even if this network request fails.
        BitcoinWidgetProvider.scheduleAlarm(context, widgetId)

        val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
            .setInputData(workDataOf(BitcoinWidgetProvider.EXTRA_WIDGET_ID to widgetId))
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .addTag("btc_widget_refresh")
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            BitcoinWidgetProvider.alarmWorkName(widgetId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }
}
