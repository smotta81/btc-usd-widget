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
            WorkManager.getInstance(context).cancelUniqueWork(immediateWorkName(id))
            widgetPrefs(context, id).edit().clear().apply()
            alarmPrefs(context, id).edit().clear().apply()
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
        fun immediateWorkName(id: Int) = "btc_refresh_now_widget_$id"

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
            return if (n in listOf(15, 30, 60)) n.toLong() else 15L
        }

        private fun constraints() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        fun scheduleUpdates(c: Context, id: Int, immediate: Boolean) {
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val wm = WorkManager.getInstance(c)
            val interval = selectedInterval(c, id)

            // PeriodicWorkRequest is persisted by WorkManager and survives process death/reboot.
            // Android enforces a 15-minute minimum and may defer execution under battery saver.
            val periodic = PeriodicWorkRequestBuilder<BitcoinUpdateWorker>(
                interval, TimeUnit.MINUTES
            )
                .setInputData(workDataOf(EXTRA_WIDGET_ID to id))
                .setConstraints(constraints())
                .addTag("btc_widget_refresh")
                .build()
            wm.enqueueUniquePeriodicWork(
                workName(id),
                ExistingPeriodicWorkPolicy.UPDATE,
                periodic
            )

            if (immediate) {
                val now = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                    .setInputData(workDataOf(EXTRA_WIDGET_ID to id))
                    .setConstraints(constraints())
                    .addTag("btc_widget_refresh")
                    .build()
                wm.enqueueUniqueWork(
                    immediateWorkName(id),
                    ExistingWorkPolicy.REPLACE,
                    now
                )
            }
        }
    }
}
