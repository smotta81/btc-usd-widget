package com.example.btcusdwidget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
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
            views.setTextViewText(R.id.change_text, "Buscando cotação")
            attachAlarmButton(context, views)
            manager.updateAppWidget(id, views)
        }
        val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>().setConstraints(networkConstraints()).build()
        WorkManager.getInstance(context).enqueueUniqueWork("btc_first_update", ExistingWorkPolicy.REPLACE, request)
    }

    override fun onEnabled(context: Context) {
        val request = PeriodicWorkRequestBuilder<BitcoinUpdateWorker>(15, TimeUnit.MINUTES).setConstraints(networkConstraints()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("btc_periodic_update", ExistingPeriodicWorkPolicy.UPDATE, request)
        val first = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>().setConstraints(networkConstraints()).build()
        WorkManager.getInstance(context).enqueueUniqueWork("btc_first_update", ExistingWorkPolicy.REPLACE, first)
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork("btc_periodic_update")
        WorkManager.getInstance(context).cancelUniqueWork("btc_first_update")
    }

    companion object {
        fun attachAlarmButton(context: Context, views: RemoteViews) {
            val intent = Intent(context, AlarmSettingsActivity::class.java)
            val pendingIntent = PendingIntent.getActivity(
                context, 4102, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.alarm_button, pendingIntent)
        }
    }

    private fun networkConstraints() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
}