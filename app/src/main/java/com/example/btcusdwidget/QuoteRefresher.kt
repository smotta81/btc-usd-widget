package com.example.btcusdwidget

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Único ponto de consulta de cotações e de desenho do widget.
 * Usado pelo alarme (BitcoinRefreshReceiver), pelo WorkManager e pelo vigia periódico.
 */
object QuoteRefresher {
    const val KEY_LAST_SUCCESSFUL_UPDATE = "last_successful_update"
    const val KEY_LAST_ATTEMPT = "last_attempt"
    private const val KEY_LAST_FAILED = "last_refresh_failed"
    private const val KEY_LAST_ERROR = "last_refresh_error"
    private const val KEY_CACHE_SYMBOL = "cache_symbol"
    private const val KEY_CACHE_PRICE = "cache_price"
    private const val KEY_CACHE_CHANGE = "cache_change"
    private const val KEY_CACHE_CURRENCY = "cache_currency"

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

    private class Quote(val price: Double, val change: Double, val currency: String)
    private class Cached(val price: Double, val change: Double, val currency: String, val time: Long)

    /** Consulta bloqueante. Retorna true se a cotação foi atualizada. Chame fora da thread principal. */
    fun refresh(context: Context, widgetId: Int, budgetMs: Long = 20_000L): Boolean {
        val app = context.applicationContext
        val prefs = BitcoinWidgetProvider.widgetPrefs(app, widgetId)
        val symbol = prefs.getString(BitcoinWidgetProvider.KEY_SYMBOL, BitcoinWidgetProvider.DEFAULT_SYMBOL)
            ?: BitcoinWidgetProvider.DEFAULT_SYMBOL
        val savedCurrency = prefs.getString(BitcoinWidgetProvider.KEY_CURRENCY, "USD") ?: "USD"
        prefs.edit().putLong(KEY_LAST_ATTEMPT, System.currentTimeMillis()).apply()
        val deadline = SystemClock.elapsedRealtime() + budgetMs

        return try {
            val quote = if (symbol == BitcoinWidgetProvider.DEFAULT_SYMBOL) fetchBitcoin(deadline)
            else fetchStock(app, symbol, savedCurrency, deadline)
            prefs.edit()
                .putString(KEY_CACHE_SYMBOL, symbol)
                .putString(KEY_CACHE_PRICE, quote.price.toString())
                .putString(KEY_CACHE_CHANGE, quote.change.toString())
                .putString(KEY_CACHE_CURRENCY, quote.currency)
                .putLong(KEY_LAST_SUCCESSFUL_UPDATE, System.currentTimeMillis())
                .putBoolean(KEY_LAST_FAILED, false)
                .remove(KEY_LAST_ERROR)
                .apply()
            render(app, widgetId)
            // Erro no alarme/notificação nunca deve apagar uma cotação válida.
            try { checkAlarm(app, widgetId, quote.price, symbol, quote.currency) } catch (_: Exception) { }
            true
        } catch (e: Exception) {
            prefs.edit()
                .putBoolean(KEY_LAST_FAILED, true)
                .putString(KEY_LAST_ERROR, (e.message ?: e.javaClass.simpleName).take(48))
                .apply()
            try { render(app, widgetId) } catch (_: Exception) { }
            false
        }
    }

    // ---------------------------------------------------------------- rede

    private fun httpGet(url: String, deadline: Long, maxMs: Long = 8_000L, bearer: String? = null): String {
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining < 1_500L) throw IOException("Tempo esgotado")
        val timeout = minOf(maxMs, remaining).toInt()
        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = timeout
            conn.readTimeout = timeout
            conn.useCaches = false
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (!bearer.isNullOrBlank()) conn.setRequestProperty("Authorization", "Bearer $bearer")
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8")

    /** Bitcoin: CoinGecko -> Yahoo -> Coinbase (preço apenas). */
    private fun fetchBitcoin(deadline: Long): Quote = try {
        val json = JSONObject(httpGet(
            "https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true",
            deadline, 4_000L
        ))
        val btc = json.getJSONObject("bitcoin")
        val price = btc.getDouble("usd")
        if (price <= 0.0) throw IOException("Preço inválido")
        Quote(price, btc.optDouble("usd_24h_change", Double.NaN), "USD")
    } catch (e: Exception) {
        try {
            fetchYahoo("BTC-USD", "USD", deadline)
        } catch (y: Exception) {
            try {
                fetchCoinbase(deadline)
            } catch (c: Exception) {
                throw IOException("CoinGecko/${y.message}; Coinbase ${c.message}")
            }
        }
    }

    private fun fetchCoinbase(deadline: Long): Quote {
        val amount = JSONObject(httpGet("https://api.coinbase.com/v2/prices/BTC-USD/spot", deadline, 4_000L))
            .getJSONObject("data").getString("amount").toDouble()
        if (amount <= 0.0) throw IOException("Preço inválido")
        return Quote(amount, Double.NaN, "USD")
    }

    /**
     * Ações e ETFs. Yahoo é a única fonte gratuita sem chave que cobre EUA e B3;
     * se falhar, usa reserva: brapi (B3, token opcional) ou Finnhub (EUA, exige chave grátis).
     */
    private fun fetchStock(context: Context, symbol: String, fallbackCurrency: String, deadline: Long): Quote {
        try {
            return fetchYahoo(symbol, fallbackCurrency, deadline)
        } catch (yahoo: Exception) {
            val keys = context.getSharedPreferences(BitcoinWidgetProvider.API_KEYS_PREFS, Context.MODE_PRIVATE)
            try {
                if (symbol.endsWith(".SA")) {
                    val token = keys.getString(BitcoinWidgetProvider.KEY_BRAPI_TOKEN, null)
                    return fetchBrapi(symbol.removeSuffix(".SA"), token, deadline)
                }
                val key = keys.getString(BitcoinWidgetProvider.KEY_FINNHUB_KEY, null)
                if (key.isNullOrBlank()) throw IOException("sem chave")
                return fetchFinnhub(symbol, key, deadline)
            } catch (fallback: Exception) {
                val name = if (symbol.endsWith(".SA")) "brapi" else "Finnhub"
                throw IOException("${yahoo.message}; $name: ${fallback.message}")
            }
        }
    }

    private fun fetchYahoo(symbol: String, fallbackCurrency: String, deadline: Long): Quote {
        var error: Exception? = null
        for (host in listOf("query1", "query2")) {
            try {
                val url = "https://$host.finance.yahoo.com/v8/finance/chart/" +
                    "${enc(symbol)}?range=1d&interval=1d"
                val result = JSONObject(httpGet(url, deadline, 3_500L))
                    .getJSONObject("chart").optJSONArray("result")?.optJSONObject(0)
                    ?: throw IOException("Ativo sem resultado")
                val meta = result.getJSONObject("meta")
                val price = meta.optDouble("regularMarketPrice", Double.NaN)
                if (price.isNaN() || price <= 0.0) throw IOException("Preço indisponível")
                val previous = meta.optDouble("chartPreviousClose", meta.optDouble("previousClose", Double.NaN))
                val change = if (previous.isNaN() || previous == 0.0) Double.NaN else (price - previous) / previous * 100.0
                return Quote(price, change, meta.optString("currency", fallbackCurrency).ifBlank { fallbackCurrency })
            } catch (e: Exception) {
                error = e
            }
        }
        throw IOException("Yahoo ${error?.message ?: "falhou"}")
    }

    /** B3 via brapi.dev (plano grátis: ~30 min de atraso, cota mensal baixa; usado só como reserva). */
    private fun fetchBrapi(ticker: String, token: String?, deadline: Long): Quote {
        val item = JSONObject(httpGet("https://brapi.dev/api/quote/${enc(ticker)}", deadline, 6_000L, token))
            .getJSONArray("results").getJSONObject(0)
        val price = item.optDouble("regularMarketPrice", Double.NaN)
        if (price.isNaN() || price <= 0.0) throw IOException("sem preço")
        return Quote(
            price,
            item.optDouble("regularMarketChangePercent", Double.NaN),
            item.optString("currency", "BRL").ifBlank { "BRL" }
        )
    }

    /** EUA (ações e ETFs) via Finnhub: chave grátis, 60 chamadas/min. */
    private fun fetchFinnhub(symbol: String, key: String, deadline: Long): Quote {
        val json = JSONObject(httpGet(
            "https://finnhub.io/api/v1/quote?symbol=${enc(symbol)}&token=${enc(key.trim())}", deadline, 6_000L
        ))
        val price = json.optDouble("c", 0.0)
        if (price <= 0.0) throw IOException("sem preço")
        return Quote(price, json.optDouble("dp", Double.NaN), "USD")
    }

    // ---------------------------------------------------------------- widget

    private fun loadCache(prefs: SharedPreferences, symbol: String): Cached? {
        // Só vale se for do ativo atualmente selecionado (evita mostrar preço do ativo anterior).
        if (prefs.getString(KEY_CACHE_SYMBOL, null) != symbol) return null
        val price = prefs.getString(KEY_CACHE_PRICE, null)?.toDoubleOrNull() ?: return null
        val change = prefs.getString(KEY_CACHE_CHANGE, null)?.toDoubleOrNull() ?: Double.NaN
        val currency = prefs.getString(KEY_CACHE_CURRENCY, "USD") ?: "USD"
        return Cached(price, change, currency, prefs.getLong(KEY_LAST_SUCCESSFUL_UPDATE, 0L))
    }

    /** Redesenha o widget a partir da última cotação válida (ou "Carregando..."/"Sem conexão"). */
    fun render(context: Context, widgetId: Int) {
        val prefs = BitcoinWidgetProvider.widgetPrefs(context, widgetId)
        val symbol = prefs.getString(BitcoinWidgetProvider.KEY_SYMBOL, BitcoinWidgetProvider.DEFAULT_SYMBOL)
            ?: BitcoinWidgetProvider.DEFAULT_SYMBOL
        val name = prefs.getString(BitcoinWidgetProvider.KEY_NAME, "Bitcoin") ?: "Bitcoin"
        val failed = prefs.getBoolean(KEY_LAST_FAILED, false)
        val error = prefs.getString(KEY_LAST_ERROR, null)
        val cached = loadCache(prefs, symbol)
        val ptBr = Locale("pt", "BR")

        val views = RemoteViews(context.packageName, R.layout.widget_bitcoin)
        views.setTextViewText(R.id.asset_name_text, name)
        views.setTextViewText(
            R.id.asset_logo,
            if (symbol == BitcoinWidgetProvider.DEFAULT_SYMBOL) "₿" else symbol.removeSuffix(".SA").take(1).uppercase(Locale.US)
        )
        views.setTextViewText(R.id.asset_ticker_text, symbol.removeSuffix(".SA"))

        if (cached == null) {
            views.setTextViewText(R.id.price_text, if (failed) "Sem conexão" else "Carregando...")
            views.setTextViewText(R.id.change_text, "--")
            views.setTextViewText(
                R.id.last_updated_text,
                if (failed) "Falha: ${error ?: "consulta indisponível"}" else "Atualizando..."
            )
        } else {
            val money = NumberFormat.getCurrencyInstance(if (cached.currency == "BRL") ptBr else Locale.US).apply {
                maximumFractionDigits = 2
                minimumFractionDigits = 2
            }
            views.setTextViewText(R.id.price_text, money.format(cached.price))
            val updatedText = if (failed) {
                "Falha${error?.let { " ($it)" } ?: ""} • última: " +
                    SimpleDateFormat("dd/MM HH:mm", ptBr).format(Date(cached.time))
            } else {
                SimpleDateFormat("'Atualizado:' dd/MM/yyyy 'às' HH:mm", ptBr).format(Date(cached.time))
            }
            views.setTextViewText(R.id.last_updated_text, updatedText)
            if (cached.change.isNaN()) {
                views.setTextViewText(R.id.change_text, "--")
                views.setTextColor(R.id.change_text, 0xFFD1D5DB.toInt())
                views.setInt(R.id.change_text, "setBackgroundResource", R.drawable.change_pill_neutral)
            } else {
                val positive = cached.change >= 0
                views.setTextViewText(
                    R.id.change_text,
                    (if (positive) "▲ +" else "▼ ") + String.format(Locale.US, "%.2f", cached.change) + "%"
                )
                views.setTextColor(R.id.change_text, if (positive) 0xFF4ADE80.toInt() else 0xFFF87171.toInt())
                views.setInt(
                    R.id.change_text, "setBackgroundResource",
                    if (positive) R.drawable.change_pill_positive else R.drawable.change_pill_negative
                )
            }
        }
        BitcoinWidgetProvider.attachSettingsButton(context, views, widgetId)
        BitcoinWidgetProvider.attachAssetButton(context, views, widgetId)
        android.appwidget.AppWidgetManager.getInstance(context).updateAppWidget(widgetId, views)
    }

    // ---------------------------------------------------------------- alerta

    private fun checkAlarm(context: Context, widgetId: Int, price: Double, symbol: String, currency: String) {
        val prefs = BitcoinWidgetProvider.alarmPrefs(context, widgetId)
        if (prefs.getString("alarm_symbol", symbol) != symbol) return
        val previous = prefs.getString(AlarmSettingsActivity.KEY_LAST_PRICE, null)?.toDoubleOrNull()
        if (!prefs.getBoolean(AlarmSettingsActivity.KEY_ACTIVE, false)) {
            prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
            return
        }
        val target = prefs.getString(AlarmSettingsActivity.KEY_TARGET, null)?.toDoubleOrNull() ?: return
        val condition = prefs.getString(AlarmSettingsActivity.KEY_CONDITION, AlarmSettingsActivity.EQUAL)
            ?: AlarmSettingsActivity.EQUAL
        val crossed = previous != null && ((previous <= target && price >= target) || (previous >= target && price <= target))
        val hit = when (condition) {
            AlarmSettingsActivity.ABOVE -> price > target
            AlarmSettingsActivity.BELOW -> price < target
            else -> crossed || "%.2f".format(Locale.US, price) == "%.2f".format(Locale.US, target)
        }
        prefs.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE, price.toString()).apply()
        if (!hit) return
        try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = "asset_price_alarm"
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(NotificationChannel(channel, "Alertas de preço", NotificationManager.IMPORTANCE_HIGH))
            }
            val pending = PendingIntent.getActivity(
                context, 4103000 + widgetId,
                Intent(context, AlarmSettingsActivity::class.java).putExtra(BitcoinWidgetProvider.EXTRA_WIDGET_ID, widgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val format = NumberFormat.getCurrencyInstance(if (currency == "BRL") Locale("pt", "BR") else Locale.US)
            val verb = when (condition) {
                AlarmSettingsActivity.ABOVE -> "superou"
                AlarmSettingsActivity.BELOW -> "caiu abaixo de"
                else -> "atingiu"
            }
            val notification = NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Alerta de preço: $symbol")
                .setContentText("$symbol $verb ${format.format(target)}; agora ${format.format(price)}")
                .setAutoCancel(true).setContentIntent(pending).build()
            manager.notify(4104000 + widgetId, notification)
            prefs.edit().putBoolean(AlarmSettingsActivity.KEY_ACTIVE, false).apply()
        } catch (_: SecurityException) { }
    }
}