package com.example.btcusdwidget

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import android.appwidget.AppWidgetManager
import android.widget.RemoteViews
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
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
        val price = bitcoin.getDouble("usd")
        val queriedAt = System.currentTimeMillis()
        updateWidgets(price, bitcoin.optDouble("usd_24h_change", Double.NaN), queriedAt)
        checkPriceAlarm(price)
        BitcoinWidgetProvider.scheduleNext(applicationContext)
        Result.success()
    } catch (_: Exception) {
        showErrorIfNeeded()
        Result.retry()
    }

    private fun updateWidgets(price: Double, change: Double, queriedAt: Long) {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, BitcoinWidgetProvider::class.java))
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        val currency = NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 2 }
        views.setTextViewText(R.id.price_text, currency.format(price))
        val dateText = SimpleDateFormat("'Atualizado:' dd/MM/yyyy 'às' HH:mm:ss", Locale("pt", "BR"))
            .format(Date(queriedAt))
        views.setTextViewText(R.id.last_updated_text, dateText)
        if (change.isNaN()) {
            views.setTextViewText(R.id.change_text, "--")
            views.setTextColor(R.id.change_text, 0xFFD1D5DB.toInt())
            views.setInt(R.id.change_text, "setBackgroundResource", R.drawable.change_pill_neutral)
        } else {
            val sign = if (change >= 0) "+" else ""
            val arrow = if (change >= 0) "▲ " else "▼ "
            views.setTextViewText(R.id.change_text, "$arrow$sign${String.format(Locale.US, "%.2f", change)}%")
            views.setTextColor(R.id.change_text, if (change >= 0) 0xFF4ADE80.toInt() else 0xFFF87171.toInt())
            views.setInt(R.id.change_text, "setBackgroundResource", if (change >= 0) R.drawable.change_pill_positive else R.drawable.change_pill_negative)
        }
        BitcoinWidgetProvider.attachSettingsButton(applicationContext, views)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    private fun checkPriceAlarm(price: Double) {
        val prefs = applicationContext.getSharedPreferences(AlarmSettingsActivity.PREFS, Context.MODE_PRIVATE)
        val previousPrice = prefs.getString(AlarmSettingsActivity.KEY_LAST_PRICE, null)?.toDoubleOrNull()
        if (!prefs.getBoolean(AlarmSettingsActivity.KEY_ACTIVE, false)) {
            prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
            return
        }
        val target = prefs.getString(AlarmSettingsActivity.KEY_TARGET, null)?.toDoubleOrNull() ?: return
        val condition = prefs.getString(AlarmSettingsActivity.KEY_CONDITION, AlarmSettingsActivity.EQUAL) ?: AlarmSettingsActivity.EQUAL
        val crossedTarget = previousPrice != null &&
            ((previousPrice <= target && price >= target) || (previousPrice >= target && price <= target))
        val hit = when (condition) {
            AlarmSettingsActivity.ABOVE -> price > target
            AlarmSettingsActivity.BELOW -> price < target
            else -> crossedTarget || String.format(Locale.US, "%.2f", price) == String.format(Locale.US, "%.2f", target)
        }
        prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
        if (hit) {
            try {
                sendAlarmNotification(price, target, condition)
                prefs.edit().putBoolean(AlarmSettingsActivity.KEY_ACTIVE, false).apply()
            } catch (_: SecurityException) {
                // Notification permission may have been denied; keep the alarm active.
            }
        }
    }

    private fun sendAlarmNotification(price: Double, target: Double, condition: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "btc_price_alarm"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Alertas de preço BTC", NotificationManager.IMPORTANCE_HIGH))
        }
        val openIntent = PendingIntent.getActivity(
            applicationContext, 4103, Intent(applicationContext, AlarmSettingsActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val conditionText = when (condition) {
            AlarmSettingsActivity.ABOVE -> "superou"
            AlarmSettingsActivity.BELOW -> "caiu abaixo de"
            else -> "atingiu"
        }
        val format = NumberFormat.getCurrencyInstance(Locale.US).apply { maximumFractionDigits = 2 }
        val notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Alerta de preço do Bitcoin")
            .setContentText("BTC ${conditionText} ${format.format(target)}. Cotação: ${format.format(price)}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("BTC ${conditionText} ${format.format(target)}. Cotação atual: ${format.format(price)}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()
        manager.notify(4104, notification)
    }

    private fun showErrorIfNeeded() {
        val manager = AppWidgetManager.getInstance(applicationContext)
        val ids = manager.getAppWidgetIds(ComponentName(applicationContext, BitcoinWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val views = RemoteViews(applicationContext.packageName, R.layout.widget_bitcoin)
        views.setTextViewText(R.id.price_text, "Sem conexão")
        views.setTextViewText(R.id.change_text, "--")
        views.setTextColor(R.id.change_text, 0xFFD1D5DB.toInt())
        views.setInt(R.id.change_text, "setBackgroundResource", R.drawable.change_pill_neutral)
        views.setTextViewText(R.id.last_updated_text, "Atualizado: consulta indisponível")
        BitcoinWidgetProvider.attachSettingsButton(applicationContext, views)
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}