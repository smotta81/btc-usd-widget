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
import java.net.URLEncoder
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BitcoinUpdateWorker(c:Context,p:WorkerParameters):Worker(c,p) {
    override fun doWork():Result=try {
        val prefs=applicationContext.getSharedPreferences(BitcoinWidgetProvider.INTERVAL_PREFS,Context.MODE_PRIVATE)
        val symbol=prefs.getString(BitcoinWidgetProvider.KEY_SYMBOL,"BTC-USD")?:"BTC-USD"
        val name=prefs.getString(BitcoinWidgetProvider.KEY_NAME,"Bitcoin")?:"Bitcoin"
        val isBtc=symbol=="BTC-USD"
        val url=if(isBtc) URL("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin&vs_currencies=usd&include_24hr_change=true")
            else URL("https://query1.finance.yahoo.com/v8/finance/chart/${URLEncoder.encode(symbol,"UTF-8")}?range=1d&interval=1d")
        val conn=(url.openConnection() as HttpURLConnection).apply {
            connectTimeout=12000;readTimeout=12000;setRequestProperty("Accept","application/json")
            setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36")
        }
        val json=JSONObject(conn.inputStream.bufferedReader().use{it.readText()});conn.disconnect()
        val price:Double;val change:Double;val currency:String
        if(isBtc){
            val b=json.getJSONObject("bitcoin");price=b.getDouble("usd");change=b.optDouble("usd_24h_change",Double.NaN);currency="USD"
        } else {
            val meta=json.getJSONObject("chart").getJSONArray("result").getJSONObject(0).getJSONObject("meta")
            price=meta.optDouble("regularMarketPrice",Double.NaN)
            val prev=meta.optDouble("chartPreviousClose",meta.optDouble("previousClose",Double.NaN))
            change=if(prev.isNaN()||prev==0.0)Double.NaN else (price-prev)/prev*100.0
            currency=meta.optString("currency",prefs.getString(BitcoinWidgetProvider.KEY_CURRENCY,"USD")?:"USD")
            if(price.isNaN())throw Exception("Preço indisponível")
        }
        update(price,change,name,symbol,currency,System.currentTimeMillis())
        checkAlarm(price,symbol,currency)
        BitcoinWidgetProvider.scheduleNext(applicationContext);Result.success()
    }catch(e:Exception){showError();Result.retry()}

    private fun update(price:Double,change:Double,name:String,symbol:String,currency:String,time:Long){
        val manager=AppWidgetManager.getInstance(applicationContext)
        val ids=manager.getAppWidgetIds(ComponentName(applicationContext,BitcoinWidgetProvider::class.java))
        val v=RemoteViews(applicationContext.packageName,R.layout.widget_bitcoin)
        val locale=if(currency=="BRL")Locale("pt","BR") else Locale.US
        val money=NumberFormat.getCurrencyInstance(locale).apply{maximumFractionDigits=2;minimumFractionDigits=2}
        v.setTextViewText(R.id.asset_name_text,name)
        v.setTextViewText(R.id.asset_logo,if(symbol=="BTC-USD") "₿" else symbol.removeSuffix(".SA").take(1).uppercase(Locale.US))
        v.setTextViewText(R.id.asset_ticker_text,if(symbol.endsWith(".SA"))symbol.removeSuffix(".SA") else symbol)
        v.setTextViewText(R.id.price_text,money.format(price))
        v.setTextViewText(R.id.last_updated_text,SimpleDateFormat("'Atualizado:' dd/MM/yyyy 'às' HH:mm",Locale("pt","BR")).format(Date(time)))
        if(change.isNaN()){
            v.setTextViewText(R.id.change_text,"--");v.setTextColor(R.id.change_text,0xFFD1D5DB.toInt());v.setInt(R.id.change_text,"setBackgroundResource",R.drawable.change_pill_neutral)
        }else{
            val positive=change>=0;val sign=if(positive)"+" else ""
            v.setTextViewText(R.id.change_text,(if(positive)"▲ " else "▼ ")+sign+String.format(Locale.US,"%.2f",change)+"%")
            v.setTextColor(R.id.change_text,if(positive)0xFF4ADE80.toInt() else 0xFFF87171.toInt())
            v.setInt(R.id.change_text,"setBackgroundResource",if(positive)R.drawable.change_pill_positive else R.drawable.change_pill_negative)
        }
        BitcoinWidgetProvider.attachSettingsButton(applicationContext,v);BitcoinWidgetProvider.attachAssetButton(applicationContext,v)
        ids.forEach{manager.updateAppWidget(it,v)}
    }

    private fun checkAlarm(price:Double,symbol:String,currency:String){
        val p=applicationContext.getSharedPreferences(AlarmSettingsActivity.PREFS,Context.MODE_PRIVATE)
        if(p.getString("alarm_symbol",symbol)!=symbol)return
        val previous=p.getString(AlarmSettingsActivity.KEY_LAST_PRICE,null)?.toDoubleOrNull()
        if(!p.getBoolean(AlarmSettingsActivity.KEY_ACTIVE,false)){p.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE,price.toString()).apply();return}
        val target=p.getString(AlarmSettingsActivity.KEY_TARGET,null)?.toDoubleOrNull()?:return
        val condition=p.getString(AlarmSettingsActivity.KEY_CONDITION,AlarmSettingsActivity.EQUAL)?:AlarmSettingsActivity.EQUAL
        val crossed=previous!=null&&((previous<=target&&price>=target)||(previous>=target&&price<=target))
        val hit=when(condition){AlarmSettingsActivity.ABOVE->price>target;AlarmSettingsActivity.BELOW->price<target;else->crossed||"%.2f".format(Locale.US,price)=="%.2f".format(Locale.US,target)}
        p.edit().putString(AlarmSettingsActivity.KEY_LAST_PRICE,price.toString()).apply()
        if(hit)try{
            val nm=applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel="asset_price_alarm"
            if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(NotificationChannel(channel,"Alertas de preço",NotificationManager.IMPORTANCE_HIGH))
            val pi=PendingIntent.getActivity(applicationContext,4103,Intent(applicationContext,AlarmSettingsActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val locale=if(currency=="BRL")Locale("pt","BR") else Locale.US
            val fmt=NumberFormat.getCurrencyInstance(locale)
            val verb=when(condition){AlarmSettingsActivity.ABOVE->"superou";AlarmSettingsActivity.BELOW->"caiu abaixo de";else->"atingiu"}
            val n=NotificationCompat.Builder(applicationContext,channel).setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Alerta de preço: $symbol").setContentText("$symbol $verb ${fmt.format(target)}; agora ${fmt.format(price)}")
                .setAutoCancel(true).setContentIntent(pi).build()
            nm.notify(4104,n);p.edit().putBoolean(AlarmSettingsActivity.KEY_ACTIVE,false).apply()
        }catch(_:SecurityException){}
    }

    private fun showError(){
        val m=AppWidgetManager.getInstance(applicationContext);val ids=m.getAppWidgetIds(ComponentName(applicationContext,BitcoinWidgetProvider::class.java))
        val v=RemoteViews(applicationContext.packageName,R.layout.widget_bitcoin)
        v.setTextViewText(R.id.price_text,"Sem conexão");v.setTextViewText(R.id.change_text,"--")
        v.setTextViewText(R.id.last_updated_text,"Atualizado: consulta indisponível")
        BitcoinWidgetProvider.attachSettingsButton(applicationContext,v);BitcoinWidgetProvider.attachAssetButton(applicationContext,v)
        ids.forEach{m.updateAppWidget(it,v)}
    }
}