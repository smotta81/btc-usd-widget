package com.example.btcusdwidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters

/** Consulta de um widget feita via WorkManager (usada ao escolher ativo/intervalo e como retry do alarme). */
class BitcoinUpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val widgetId = inputData.getInt(BitcoinWidgetProvider.EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return Result.failure()
        return when {
            QuoteRefresher.refresh(applicationContext, widgetId, 25_000L) -> Result.success()
            runAttemptCount < 3 -> Result.retry()
            else -> Result.failure() // o próximo alarme tentará de novo
        }
    }
}

/**
 * Vigia periódico (15 min): se o encadeamento de alarmes foi interrompido (Doze, economia de bateria
 * do fabricante, etc.), detecta o atraso, reagenda o alarme e atualiza o widget.
 */
class BitcoinWatchdogWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    override fun doWork(): Result {
        val ctx = applicationContext
        val ids = AppWidgetManager.getInstance(ctx)
            .getAppWidgetIds(ComponentName(ctx, BitcoinWidgetProvider::class.java))
        ids.forEach { id ->
            val intervalMs = BitcoinWidgetProvider.selectedInterval(ctx, id) * 60_000L
            val lastAttempt = BitcoinWidgetProvider.widgetPrefs(ctx, id).getLong(QuoteRefresher.KEY_LAST_ATTEMPT, 0L)
            if (System.currentTimeMillis() - lastAttempt > intervalMs * 3 / 2) {
                BitcoinWidgetProvider.scheduleAlarm(ctx, id)
                QuoteRefresher.refresh(ctx, id, 20_000L)
            }
        }
        return Result.success()
    }
}