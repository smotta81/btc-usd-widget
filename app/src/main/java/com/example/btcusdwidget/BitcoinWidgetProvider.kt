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
    override fun onUpdate(context:Context,manager:AppWidgetManager,ids:IntArray) {
        ids.forEach { id ->
            val v=RemoteViews(context.packageName,R.layout.widget_bitcoin)
            v.setTextViewText(R.id.price_text,"Carregando...")
            v.setTextViewText(R.id.change_text,"--")
            attachSettingsButton(context,v);attachAssetButton(context,v);manager.updateAppWidget(id,v)
        }
        scheduleUpdates(context,true)
    }
    override fun onEnabled(context:Context){scheduleUpdates(context,true)}
    override fun onDisabled(context:Context){WorkManager.getInstance(context).cancelUniqueWork(REFRESH_WORK)}
    companion object {
        const val REFRESH_WORK="btc_refresh_loop"
        const val INTERVAL_PREFS="btc_widget_settings"
        const val KEY_INTERVAL="refresh_interval_minutes"
        const val KEY_SYMBOL="selected_symbol"
        const val KEY_NAME="selected_name"
        const val KEY_CURRENCY="selected_currency"
        fun attachSettingsButton(c:Context,v:RemoteViews){
            val pi=PendingIntent.getActivity(c,4102,Intent(c,AlarmSettingsActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.settings_button,pi)
        }
        fun attachAssetButton(c:Context,v:RemoteViews){
            val pi=PendingIntent.getActivity(c,4101,Intent(c,AssetPickerActivity::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            v.setOnClickPendingIntent(R.id.asset_logo,pi)
        }
        fun selectedInterval(c:Context):Long {
            val n=c.getSharedPreferences(INTERVAL_PREFS,Context.MODE_PRIVATE).getInt(KEY_INTERVAL,15)
            return n.toLong().coerceIn(15L,60L)
        }
        fun scheduleUpdates(c:Context,immediate:Boolean){
            val wm=WorkManager.getInstance(c);wm.cancelUniqueWork(REFRESH_WORK)
            val req=OneTimeWorkRequestBuilder<BitcoinUpdateWorker>()
                .setInitialDelay(if(immediate)0 else selectedInterval(c),TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            wm.enqueueUniqueWork(REFRESH_WORK,ExistingWorkPolicy.REPLACE,req)
        }
        fun scheduleNext(c:Context){
            val comp=ComponentName(c,BitcoinWidgetProvider::class.java)
            if(AppWidgetManager.getInstance(c).getAppWidgetIds(comp).isEmpty())return
            val req=OneTimeWorkRequestBuilder<BitcoinUpdateWorker>().setInitialDelay(selectedInterval(c),TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            WorkManager.getInstance(c).enqueueUniqueWork(REFRESH_WORK,ExistingWorkPolicy.APPEND_OR_REPLACE,req)
        }
    }
}