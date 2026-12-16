package com.example.btcusdwidget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.work.*
import java.util.concurrent.TimeUnit

class BitcoinWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { id ->
            // Mostra a última cotação válida (ou "Carregando...") em vez de apagar o valor.
            QuoteRefresher.render(context, id)
            scheduleUpdates(context, id, true)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        appWidgetIds.forEach { id ->
            val wm = WorkManager.getInstance(context)
            wm.cancelUniqueWork(workName(id))
            wm.cancelUniqueWork(immediateWorkName(id))
            wm.cancelUniqueWork(alarmWorkName(id))
            cancelAlarm(context, id)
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
        const val API_KEYS_PREFS = "btc_widget_api_keys"
        const val KEY_FINNHUB_KEY = "finnhub_key"
        const val KEY_BRAPI_TOKEN = "brapi_token"

        fun widgetPrefsName(id: Int) = "${INTERVAL_PREFS}_$id"
        fun alarmPrefsName(id: Int) = "${AlarmSettingsActivity.PREFS}_$id"
        fun widgetPrefs(c: Context, id: Int) =
            c.getSharedPreferences(widgetPrefsName(id), Context.MODE_PRIVATE)
        fun alarmPrefs(c: Context, id: Int) =
            c.getSharedPreferences(alarmPrefsName(id), Context.MODE_PRIVATE)
        fun workName(id: Int) = "btc_refresh_widget_$id"
        fun immediateWorkName(id: Int) = "btc_refresh_now_widget_$id"
        fun alarmWorkName(id: Int) = "btc_refresh_alarm_widget_$id"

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

        private fun refreshPendingIntent(c: Context, id: Int): PendingIntent {
            val intent = Intent(c, BitcoinRefreshReceiver::class.java)
                .putExtra(EXTRA_WIDGET_ID, id)
            return PendingIntent.getBroadcast(
                c, 4200000 + id, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        fun cancelAlarm(c: Context, id: Int) {
            val alarm = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            alarm.cancel(refreshPendingIntent(c, id))
        }

        /** Android 12+ exige que o usuário libere "Alarmes e lembretes" para alarmes exatos. */
        fun canUseExactAlarms(c: Context): Boolean {
            if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return true
            val alarm = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            return alarm.canScheduleExactAlarms()
        }

        fun scheduleAlarm(c: Context, id: Int) {
            val alarm = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val triggerAt = SystemClock.elapsedRealtime() +
                TimeUnit.MINUTES.toMillis(selectedInterval(c, id))
            val pending = refreshPendingIntent(c, id)
            // Alarme exato dispara no horário escolhido; o inexato pode atrasar muito em Doze/economia de bateria.
            try {
                if (canUseExactAlarms(c)) {
                    alarm.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
                } else {
                    alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
                }
            } catch (e: SecurityException) {
                // Permissão revogada no meio do caminho: cai para o alarme inexato.
                alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pending)
            }
        }

        const val WATCHDOG_NAME = "btc_widget_watchdog"

        fun ensureWatchdog(c: Context) {
            val request = PeriodicWorkRequestBuilder<BitcoinWatchdogWorker>(15, TimeUnit.MINUTES)
                .addTag("btc_widget_refresh")
                .build()
            WorkManager.getInstance(c)
                .enqueueUniquePeriodicWork(WATCHDOG_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun scheduleUpdates(c: Context, id: Int, immediate: Boolean) {
            if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
            val wm = WorkManager.getInstance(c)
            ensureWatchdog(c)

            // AlarmManager acts as the recurring trigger; WorkManager performs network work safely.
            // Cancel the older periodic chain to avoid duplicate requests.
            wm.cancelUniqueWork(workName(id))
            cancelAlarm(c, id)
            scheduleAlarm(c, id)

            if (immediate) {
                val now = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                    .setInputData(workDataOf(EXTRA_WIDGET_ID to id))
                    .addTag("btc_widget_refresh")
                    .build()
                wm.enqueueUniqueWork(immediateWorkName(id), ExistingWorkPolicy.REPLACE, now)
            }
        }
    }
}