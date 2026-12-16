package com.example.btcusdwidget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.work.BackoffPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class BitcoinRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext

        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, BitcoinWidgetProvider::class.java))
            ids.forEach { BitcoinWidgetProvider.scheduleUpdates(app, it, true) }
            return
        }

        val widgetId = intent.getIntExtra(
            BitcoinWidgetProvider.EXTRA_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return

        // Reagenda o próximo ciclo antes de tudo, mesmo que a consulta falhe.
        BitcoinWidgetProvider.scheduleAlarm(app, widgetId)

        // A consulta é feita aqui mesmo: o alarme dá uma janela curta com rede liberada,
        // enquanto um job do WorkManager poderia ser adiado pelo Doze por muito tempo.
        val pending = goAsync()
        thread {
            try {
                if (!QuoteRefresher.refresh(app, widgetId, 9_000L)) {
                    // Falhou dentro da janela: o WorkManager tenta de novo com backoff.
                    val retry = OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                        .setInputData(workDataOf(BitcoinWidgetProvider.EXTRA_WIDGET_ID to widgetId))
                        .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
                        .addTag("btc_widget_refresh")
                        .build()
                    WorkManager.getInstance(app).enqueueUniqueWork(
                        BitcoinWidgetProvider.alarmWorkName(widgetId),
                        ExistingWorkPolicy.REPLACE,
                        retry
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}