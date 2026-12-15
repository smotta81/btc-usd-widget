package com.example.btcusdwidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.widget.RemoteViews
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.Locale

class BitcoinUpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try {
        val connection = (URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "BTCUSDHomeWidget/1.0")
        }
        val body = connection.inputStream.bufferedReader().use { it.readText() }
        connection.disconnect()
        val bitcoin = JSONObject(body).getJSONObject("bitcoin")
        updateWidgets(bitcoin.getDouble("usd"), bitcoin.optDouble("usd_24h_change", Double.NaN))
        Result.success()
    } catch (_: Exception) {
        showErrorIfNeeded()
        Result.retry()
    }

    private fun updateWidgets(price: Double, change: Double) {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, BitcoinWidgetProvider::class.java))
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        val currency = NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 2 }
        views.setTextViewText(R.id.price_text, currency.format(price))
        if (change.isNaN()) {
            views.setTextViewText(R.id.change_text, "Variação 24h indisponível")
            views.setTextColor(R.id.change_text, 0xFF9CA3AF.toInt())
        } else {
            val positive = change >= 0
            val sign = if (positive) "+" else ""
            views.setTextViewText(R.id.change_text, "$sign${String.format(Locale.US, "%.2f", change)}% nas últimas 24h")
            views.setTextColor(R.id.change_text, if (positive) 0xFF22C55E.toInt() else 0xFFEF4444.toInt())
        }
        views.setTextViewText(R.id.updated_label, "BTC/USD")
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    private fun showErrorIfNeeded() {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, BitcoinWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        views.setTextViewText(R.id.price_text, "Sem conexão")
        views.setTextViewText(R.id.change_text, "Tentaremos novamente")
        views.setTextColor(R.id.change_text, 0xFF9CA3AF.toInt())
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}
