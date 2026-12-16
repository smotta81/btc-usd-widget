package com.example.btcusdwidget

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.view.ViewGroup
import android.widget.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class AssetPickerActivity : Activity() {
    private var market = "US"
    private var widgetId: Int = android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var query: EditText
    private lateinit var results: LinearLayout
    private lateinit var status: TextView
    private fun dp(v:Int)=(v*resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(BitcoinWidgetProvider.EXTRA_WIDGET_ID, android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(14),dp(16),dp(10));setBackgroundColor(Color.rgb(24,24,24)) }
        root.addView(TextView(this).apply { text="Selecionar ativo";textSize=21f;setTextColor(Color.WHITE) })
        val group=RadioGroup(this).apply { orientation=RadioGroup.HORIZONTAL }
        val us=RadioButton(this).apply { id=1;text="EUA (ações e ETFs)";setTextColor(Color.WHITE) }
        val br=RadioButton(this).apply { id=2;text="Brasil (B3)";setTextColor(Color.WHITE) }
        group.addView(us);group.addView(br);group.check(1)
        group.setOnCheckedChangeListener { _,id->market=if(id==2)"BR" else "US";searchAssets() }
        root.addView(group)
        query=EditText(this).apply { hint="Nome ou ticker (AAPL, PETR4...)";setTextColor(Color.WHITE);setHintTextColor(Color.LTGRAY);setSingleLine(true) }
        root.addView(query,LinearLayout.LayoutParams(-1,dp(48)))
        root.addView(Button(this).apply { text="Pesquisar";setOnClickListener { searchAssets() } })
        status=TextView(this).apply { setTextColor(Color.LTGRAY);textSize=12f }
        root.addView(status)
        val scroll=ScrollView(this);results=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL };scroll.addView(results)
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f));setContentView(root)
        searchAssets()
    }

    private fun searchAssets() {
        val term=query.text.toString().trim()
        if(term.isEmpty()){status.text="Digite um nome ou ticker.";return}
        status.text="Pesquisando...";results.removeAllViews()
        thread {
            try {
                val q=URLEncoder.encode(term,"UTF-8")
                val c=(URL("https://query1.finance.yahoo.com/v1/finance/search?q=$q&region=$market&quotesCount=30&newsCount=0").openConnection() as HttpURLConnection).apply {
                    connectTimeout=12000;readTimeout=12000;setRequestProperty("User-Agent","Mozilla/5.0")
                }
                val json=JSONObject(c.inputStream.bufferedReader().use{it.readText()});c.disconnect()
                val arr=json.optJSONArray("quotes")
                val items=mutableListOf<Triple<String,String,String>>()
                if(arr!=null) for(i in 0 until arr.length()){
                    val o=arr.getJSONObject(i);val sym=o.optString("symbol");val type=o.optString("quoteType")
                    val isBr=sym.endsWith(".SA")
                    if((type=="EQUITY"||type=="ETF") && ((market=="BR")==isBr))
                        items.add(Triple(sym,o.optString("shortname",o.optString("longname",sym)),type))
                }
                runOnUiThread {
                    results.removeAllViews()
                    status.text=if(items.isEmpty())"Nenhum resultado encontrado." else "Resultados: "+items.size
                    addManualRow(term)
                    items.forEach { item ->
                        val row=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(9),dp(10),dp(9));setBackgroundColor(Color.rgb(43,43,43)) }
                        row.addView(TextView(this).apply { text=item.first+"  •  "+item.third;setTextColor(0xFFF7931A.toInt());textSize=15f })
                        row.addView(TextView(this).apply { text=item.second;setTextColor(Color.WHITE);textSize=12f })
                        row.setOnClickListener { choose(item.first,item.second,if(market=="BR")"BRL" else "USD") }
                        val lp=LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(6);results.addView(row,lp)
                    }
                }
            } catch(e:Exception) { runOnUiThread { status.text="Falha na pesquisa; você pode usar o ticker digitado.";addManualRow(term) } }
        }
    }

    /** Se a busca do Yahoo falhar ou não achar o ativo, permite usar o ticker digitado diretamente. */
    private fun addManualRow(term:String) {
        var sym=term.trim().uppercase()
        if(sym.isEmpty()) return
        if(market=="BR" && !sym.endsWith(".SA")) sym+=".SA"
        val row=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(10),dp(9),dp(10),dp(9));setBackgroundColor(Color.rgb(43,43,43)) }
        row.addView(TextView(this).apply { text="Usar ticker digitado: "+sym;setTextColor(0xFFF7931A.toInt());textSize=15f })
        row.addView(TextView(this).apply { text="Sem validação da pesquisa; o preço será consultado direto.";setTextColor(Color.WHITE);textSize=12f })
        val label=sym.removeSuffix(".SA")
        row.setOnClickListener { choose(sym,label,if(market=="BR")"BRL" else "USD") }
        val lp=LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(6);results.addView(row,lp)
    }

    private fun choose(symbol:String,name:String,currency:String) {
        BitcoinWidgetProvider.widgetPrefs(this, widgetId).edit()
            .putString(BitcoinWidgetProvider.KEY_SYMBOL,symbol).putString(BitcoinWidgetProvider.KEY_NAME,name)
            .putString(BitcoinWidgetProvider.KEY_CURRENCY,currency).apply()
        BitcoinWidgetProvider.alarmPrefs(this, widgetId).edit()
            .putBoolean(AlarmSettingsActivity.KEY_ACTIVE,false).putString(AlarmSettingsActivity.KEY_TARGET,"")
            .putString(AlarmSettingsActivity.KEY_LAST_PRICE,"").apply()
        BitcoinWidgetProvider.widgetPrefs(this, widgetId).edit().putBoolean("last_refresh_failed", false).apply()
        QuoteRefresher.render(this, widgetId) // mostra já o novo ativo, com "Carregando..."
        BitcoinWidgetProvider.scheduleUpdates(this, widgetId, true)
        Toast.makeText(this,"Ativo selecionado: $symbol",Toast.LENGTH_SHORT).show();finish()
    }
}