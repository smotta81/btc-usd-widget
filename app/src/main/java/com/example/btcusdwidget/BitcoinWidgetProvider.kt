package com.example.btcusdwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.work.*
import java.util.concurrent.TimeUnit

class BitcoinWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            val views = RemoteViews(context.packageName, R.layout.widget_bitcoin)
            views.setTextViewText(R.id.price_text, "Carregando...")
            views.setTextViewText(R.id.change_text, "--")
            attachSettingsButton(context, views)
            manager.updateAppWidget(id, views)
        }
        scheduleUpdates(context, immediate = true)
    }

    override fun onEnabled(context: Context) {
        scheduleUpdates(context, immediate = true)
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(REFRESH_WORK)
    }

    companion object {
        const val REFRESH_WORK = "btc_refresh_loop"
        const val INTERVAL_PREFS = "btc_widget_settings"
        const val KEY_INTERVAL = "refresh_interval_minutes"

        fun attachSettingsButton(context: Context, views: RemoteViews) {
            val intent = Intent(context, AlarmSettingsActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context, 4102, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.settings_button, pendingIntent)
        }

        fun selectedInterval(context: Context): Long {
            val minutes = context.getSharedPreferences(INTERVAL_PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_INTERVAL, 15)
            return minutes.toLong().coerceIn(1L, 30L)
        }

        fun scheduleUpdates(context: Context, immediate: Boolean) {
            val manager = WorkManager.getInstance(context)
            manager.cancelUniqueWork(REFRESH_WORK)
            val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                .setInitialDelay(if (immediate) 0 else selectedInterval(context), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            manager.enqueueUniqueWork(REFRESH_WORK, ExistingWorkPolicy.REPLACE, request)
        }

        fun scheduleNext(context: Context) {
            val component = ComponentName(context, BitcoinWidgetProvider::class.java)
            if (AppWidgetManager.getInstance(context).getAppWidgetIds(component).isEmpty()) return
            val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                .setInitialDelay(selectedInterval(context), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                REFRESH_WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, request
            )
        }
    }
}