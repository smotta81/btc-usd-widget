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
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            val v = RemoteViews(context.packageName, R.layout.widget_bitcoin)
            v.setTextViewText(R.id.price_text, "Carregando...")
            v.setTextViewText(R.id.change_text, "--")
            attachSettingsButton(context, v, id)
            attachAssetButton(context, v, id)
            manager.updateAppWidget(id, v)
            scheduleUpdates(context, id, true)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            WorkManager.getInstance(context).cancelUniqueWork(workName(id))
            context.deleteSharedPreferences(widgetPrefsName(id))
            context.deleteSharedPreferences(alarmPrefsName(id))
        }
    }

    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag("btc_widget_refresh")
    }

    companion object {
        const val INTERVAL_PREFS = "btc_widget_settings"
        const val KEY_INTERVAL = "refresh_interval_minutes"
        const val KEY_SYMBOL = "selected_symbol"
        const val KEY_NAME = "selected_name"
        const val KEY_CURRENCY = "selected_currency"
        const val EXTRA_WIDGET_ID = "appWidgetId"
        const val DEFAULT_SYMBOL = "BTC-USD"

        fun widgetPrefsName(id: Int) = "${INTERVAL_PREFS}_$id"
        fun alarmPrefsName(id: Int) = "${AlarmSettingsActivity.PREFS}_$id"
        fun widgetPrefs(c: Context, id: Int) =
            c.getSharedPreferences(widgetPrefsName(id), Context.MODE_PRIVATE)
        fun alarmPrefs(c: Context, id: Int) =
            c.getSharedPreferences(alarmPrefsName(id), Context.MODE_PRIVATE)
        fun workName(id: Int) = "btc_refresh_widget_$id"

        fun attachSettingsButton(c: Context, v: RemoteViews, id: Int) {
            val intent = Intent(c, AlarmSettingsActivity::class.java)
                .putExtra(EXTRA_WIDGET_ID, id)
            val pi = PendingIntent.getActivity(
                c, 4102000 + id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.settings_button, pi)
        }

        fun attachAssetButton(c: Context, v: RemoteViews, id: Int) {
            val intent = Intent(c, AssetPickerActivity::class.java)
                .putExtra(EXTRA_WIDGET_ID, id)
            val pi = PendingIntent.getActivity(
                c, 4101000 + id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            v.setOnClickPendingIntent(R.id.asset_logo, pi)
        }

        fun selectedInterval(c: Context, id: Int): Long {
            val n = widgetPrefs(c, id).getInt(KEY_INTERVAL, 15)
            return n.toLong().coerceIn(15L, 60L)
        }

        fun scheduleUpdates(c: Context, id: Int, immediate: Boolean) {
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                .setInputData(workDataOf(EXTRA_WIDGET_ID to id))
                .setInitialDelay(if (immediate) 0 else selectedInterval(c, id), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("btc_widget_refresh")
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(workName(id), ExistingWorkPolicy.REPLACE, request)
        }

        fun scheduleNext(c: Context, id: Int) {
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val component = ComponentName(c, BitcoinWidgetProvider::class.java)
            if (AppWidgetManager.getInstance(c).getAppWidgetIds(component).none { it == id }) return
            val request = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                .setInputData(workDataOf(EXTRA_WIDGET_ID to id))
                .setInitialDelay(selectedInterval(c, id), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("btc_widget_refresh")
                .build()
            WorkManager.getInstance(c).enqueueUniqueWork(workName(id), ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
