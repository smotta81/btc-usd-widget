package com.example.btcusdwidget

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BitcoinUpdateWorker(c: Context, p: WorkerParameters) : Worker(c, p) {
    companion object {
        private const val KEY_LAST_SUCCESSFUL_UPDATE = "last_successful_update"
    }

    override fun doWork(): Result {
        val widgetId = inputData.getInt(BitcoinWidgetProvider.EXTRA_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return Result.failure()
        return try {
            val prefs = BitcoinWidgetProvider.widgetPrefs(applicationContext, widgetId)
            val symbol = prefs.getString(BitcoinWidgetProvider.KEY_SYMBOL, BitcoinWidgetProvider.DEFAULT_SYMBOL) ?: BitcoinWidgetProvider.DEFAULT_SYMBOL
            val name = prefs.getString(BitcoinWidgetProvider.KEY_NAME, "Bitcoin") ?: "Bitcoin"
            val isBtc = symbol == BitcoinWidgetProvider.DEFAULT_SYMBOL
            val url = if (isBtc) {
                URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true")
            } else {
                URL("https://query1.finance.yahoo.com/v8/finance/chart/${URLEncoder.encode(symbol, "UTF-8")}?range=1d&interval=1d")
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            conn.disconnect()
            val price: Double
            val change: Double
            val currency: String
            if (isBtc) {
                val bitcoin = json.getJSONObject("bitcoin")
                price = bitcoin.getDouble("usd")
                change = bitcoin.optDouble("usd_24h_change", Double.NaN)
                currency = "USD"
            } else {
                val meta = json.getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
                price = meta.optDouble("regularMarketPrice", Double.NaN)
                val previous = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", Double.NaN))
                change = if (previous.isNaN() || previous == 0.0) Double.NaN else (price - previous) / previous * 100.0
                currency = meta.optString("currency", prefs.getString(BitcoinWidgetProvider.KEY_CURRENCY, "USD") ?: "USD")
                if (price.isNaN()) throw Exception("Preço indisponível")
            }
            val updatedAt = System.currentTimeMillis()
            update(widgetId, price, change, name, symbol, currency, updatedAt)
            // Mark the quote as valid before processing optional alert notifications.
            // An alarm/notification error must never replace a valid price with "Sem conexão".
            BitcoinWidgetProvider.widgetPrefs(applicationContext, widgetId)
                .edit().putLong(KEY_LAST_SUCCESSFUL_UPDATE, updatedAt).apply()
            try {
                checkAlarm(widgetId, price, symbol, currency)
            } catch (_: Exception) {
                // Price retrieval succeeded; ignore failures isolated to alarm processing.
            }
            Result.success()
        } catch (e: Exception) {
            val widgetPrefs = BitcoinWidgetProvider.widgetPrefs(applicationContext, widgetId)
            val alarmPrefs = BitcoinWidgetProvider.alarmPrefs(applicationContext, widgetId)
            val hasPreviousQuote =
                widgetPrefs.getLong(KEY_LAST_SUCCESSFUL_UPDATE, 0L) > 0L ||
                !alarmPrefs.getString(AlarmSettingsActivity.KEY_LAST_PRICE, null).isNullOrBlank()
            // Keep the last valid quote visible during a temporary API/network failure.
            if (!hasPreviousQuote) showError(widgetId)
            Result.retry()
        }
    }

    private fun update(widgetId: Int, price: Double, change: Double, name: String, symbol: String, currency: String, time: Long) {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        val locale = if (currency == "BRL") Locale("pt", "BR") else Locale.US
        val money = NumberFormat.getCurrencyInstance(locale).apply {
            maximumFractionDigits = 2
            minimumFractionDigits = 2
        }
        views.setTextViewText(R.id.asset_name_text, name)
        views.setTextViewText(R.id.asset_logo, if (symbol == "BTC-USD") "₿" else symbol.removeSuffix(".SA").take(1).uppercase(Locale.US))
        views.setTextViewText(R.id.asset_ticker_text, if (symbol.endsWith(".SA")) symbol.removeSuffix(".SA") else symbol)
        views.setTextViewText(R.id.price_text, money.format(price))
        views.setTextViewText(R.id.last_updated_text, SimpleDateFormat("'Atualizado:' dd/MM/yyyy 'às' HH:mm", Locale("pt", "BR")).format(Date(time)))
        if (change.isNaN()) {
            views.setTextViewText(R.id.change_text, "--")
            views.setTextColor(R.id.change_text, 0xFFD1D5DB.toInt())
            views.setInt(R.id.change_text, "setBackgroundResource", R.drawable.change_pill_neutral)
        } else {
            val positive = change >= 0
            val sign = if (positive) "+" else ""
            views.setTextViewText(R.id.change_text, (if (positive) "▲ " else "▼ ") + sign + String.format(Locale.US, "%.2f", change) + "%")
            views.setTextColor(R.id.change_text, if (positive) 0xFF4ADE80.toInt() else 0xFFF87171.toInt())
            views.setInt(R.id.change_text, "setBackgroundResource", if (positive) R.drawable.change_pill_positive else R.drawable.change_pill_negative)
        }
        BitcoinWidgetProvider.attachSettingsButton(applicationContext, views, widgetId)
        BitcoinWidgetProvider.attachAssetButton(applicationContext, views, widgetId)
        manager.updateAppWidget(widgetId, views)
    }

    private fun checkAlarm(widgetId: Int, price: Double, symbol: String, currency: String) {
        val prefs = BitcoinWidgetProvider.alarmPrefs(applicationContext, widgetId)
        if (prefs.getString("alarm_symbol", symbol) != symbol) return
        val previous = prefs.getString(AlarmSettingsActivity.KEY_LAST_PRICE, null)?.toDoubleOrNull()
        if (!prefs.getBoolean(AlarmSettingsActivity.KEY_ACTIVE, false)) {
            prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
            return
        }
        val target = prefs.getString(AlarmSettingsActivity.KEY_TARGET, null)?.toDoubleOrNull() ?: return
        val condition = prefs.getString(AlarmSettingsActivity.KEY_CONDITION, AlarmSettingsActivity.EQUAL) ?: AlarmSettingsActivity.EQUAL
        val crossed = previous != null && ((previous <= target && price >= target) || (previous >= target && price <= target))
        val hit = when (condition) {
            AlarmSettingsActivity.ABOVE -> price > target
            AlarmSettingsActivity.BELOW -> price < target
            else -> crossed || "%.2f".format(Locale.US, price) == "%.2f".format(Locale.US, target)
        }
        prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
        if (hit) try {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = "asset_price_alarm"
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channel, "Alertas de preço", NotificationManager.IMPORTANCE_HIGH))
            val pending = PendingIntent.getActivity(
                applicationContext, 4103000 + widgetId,
                Intent(applicationContext, AlarmSettingsActivity::class.java).putExtra(BitcoinWidgetProvider.EXTRA_WIDGET_ID, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val locale = if (currency == "BRL") Locale("pt", "BR") else Locale.US
            val format = NumberFormat.getCurrencyInstance(locale)
            val verb = when (condition) {
                AlarmSettingsActivity.ABOVE -> "superou"
                AlarmSettingsActivity.BELOW -> "caiu abaixo de"
                else -> "atingiu"
            }
            val notification = NotificationCompat.Builder(applicationContext, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Alerta de preço: $symbol")
                .setContentText("$symbol $verb ${format.format(target)}; agora ${format.format(price)}")
                .setAutoCancel(true).setContentIntent(pending).build()
            manager.notify(4104000 + widgetId, notification)
            prefs.edit().putBoolean(AlarmSettingsActivity.KEY_ACTIVE, false).apply()
        } catch (_: SecurityException) { }
    }

    private fun showError(widgetId: Int) {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        views.setTextViewText(R.id.price_text, "Sem conexão")
        views.setTextViewText(R.id.change_text, "--")
        views.setTextViewText(R.id.last_updated_text, "Atualizado: consulta indisponível")
        BitcoinWidgetProvider.attachSettingsButton(applicationContext, views, widgetId)
        BitcoinWidgetProvider.attachAssetButton(applicationContext, views, widgetId)
        manager.updateAppWidget(widgetId, views)
    }
}
