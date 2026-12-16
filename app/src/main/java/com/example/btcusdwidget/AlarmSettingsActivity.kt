package com.example.btcusdwidget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

class AlarmSettingsActivity : Activity() {
    companion object {
        const val PREFS = "btc_price_alarm_prefs"
        const val KEY_ACTIVE = "active"
        const val KEY_TARGET = "target"
        const val KEY_LAST_PRICE = "last_price"
        const val KEY_CONDITION = "condition"
        const val EQUAL = "equal"
        const val ABOVE = "above"
        const val BELOW = "below"
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private val darkText = Color.rgb(38, 38, 38)
    private val orange = Color.rgb(224, 145, 35)

    private fun sectionTitle(value: String, top: Int = 12) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(darkText)
        setTypeface(null, Typeface.BOLD)
        setPadding(0, dp(top), 0, dp(5))
    }

    private fun hintLink(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 12f
        setTextColor(Color.rgb(0, 105, 92))
        paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
        setPadding(0, dp(8), 0, dp(2))
        setOnClickListener {
            try { onClick() } catch (_: Exception) {
                Toast.makeText(this@AlarmSettingsActivity, "Abra as configurações do app manualmente", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun roundedBackground(color: Int, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(10).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun radio(label: String, idValue: Int, tint: Int = orange) = RadioButton(this).apply {
        id = idValue
        text = label
        textSize = 13f
        setTextColor(darkText)
        buttonTintList = android.content.res.ColorStateList.valueOf(tint)
        setPadding(dp(3), dp(4), dp(8), dp(4))
        minHeight = dp(44)
    }

    private fun formatAmount(value: String): String {
        val parsed = value.replace(",", "").toBigDecimalOrNull() ?: return value
        val symbols = DecimalFormatSymbols(Locale.US)
        return DecimalFormat("#,##0.##", symbols).format(parsed)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7101)
        }
        showSettingsDialog()
    }

    private fun showSettingsDialog() {
        val widgetId = intent.getIntExtra(BitcoinWidgetProvider.EXTRA_WIDGET_ID, android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID)
        if (widgetId == android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val alarmPrefs = BitcoinWidgetProvider.alarmPrefs(this, widgetId)
        val settingsPrefs = BitcoinWidgetProvider.widgetPrefs(this, widgetId)
        val selectedSymbol = settingsPrefs.getString(BitcoinWidgetProvider.KEY_SYMBOL, "BTC-USD") ?: "BTC-USD"
        val selectedCurrency = settingsPrefs.getString(BitcoinWidgetProvider.KEY_CURRENCY, "USD") ?: "USD"

        val intervalGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val intervals = listOf(15, 30, 60)
        intervals.forEach { minutes ->
            val option = radio("$minutes min", minutes)
            intervalGroup.addView(option, RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        val currentInterval = settingsPrefs.getInt(BitcoinWidgetProvider.KEY_INTERVAL, 15)
        intervalGroup.check(currentInterval.takeIf { it in intervals } ?: 15)

        val dollarPrefix = TextView(this).apply {
            text = if (selectedCurrency == "BRL") "R$" else "$"
            textSize = 19f
            setTextColor(Color.rgb(247, 147, 26))
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(38)
        }
        val input = EditText(this).apply {
            hint = "Ex.: 50,000.00"
            setHintTextColor(Color.LTGRAY)
            setTextColor(Color.WHITE)
            textSize = 18f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            filters = arrayOf(InputFilter.LengthFilter(18))
            setSingleLine(true)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = null
            val saved = alarmPrefs.getString(KEY_TARGET, "") ?: ""
            setText(if (saved.isBlank()) "" else formatAmount(saved))
            setSelectAllOnFocus(true)
        }
        var formatting = false
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(editable: Editable?) {
                if (formatting || editable == null) return
                val raw = editable.toString()
                val clean = raw.replace(",", "").filter { it.isDigit() || it == '.' }
                if (clean.count { it == '.' } > 1) return
                val formatted = if (clean.isBlank() || clean == ".") clean else {
                    val parts = clean.split(".", limit = 2)
                    val whole = parts[0].toLongOrNull()?.let {
                        DecimalFormat("#,##0", DecimalFormatSymbols(Locale.US)).format(it)
                    } ?: parts[0]
                    whole + if (parts.size > 1) "." + parts[1].take(2) else ""
                }
                if (formatted != raw) {
                    formatting = true
                    input.setText(formatted)
                    input.setSelection(formatted.length)
                    formatting = false
                }
            }
        })

        val inputContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(Color.rgb(42, 42, 42), Color.rgb(82, 82, 82))
            setPadding(dp(8), 0, dp(8), 0)
            addView(dollarPrefix, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(50)))
            addView(input, LinearLayout.LayoutParams(0, dp(50), 1f))
        }

        val conditionGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val equal = radio("Igual a", 101, Color.rgb(0, 137, 123))
        val above = radio("Maior que", 102, Color.rgb(0, 137, 123))
        val below = radio("Menor que", 103, Color.rgb(0, 137, 123))
        listOf(equal, above, below).forEach {
            conditionGroup.addView(it, RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        conditionGroup.check(when (alarmPrefs.getString(KEY_CONDITION, EQUAL)) {
            ABOVE -> above.id
            BELOW -> below.id
            else -> equal.id
        })

        val keyPrefs = getSharedPreferences(BitcoinWidgetProvider.API_KEYS_PREFS, MODE_PRIVATE)
        fun keyField(hintText: String, saved: String) = EditText(this).apply {
            hint = hintText
            setHintTextColor(Color.LTGRAY)
            setTextColor(Color.WHITE)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = roundedBackground(Color.rgb(42, 42, 42), Color.rgb(82, 82, 82))
            setText(saved)
        }
        val finnhubInput = keyField("Chave Finnhub (ações/ETFs EUA)", keyPrefs.getString(BitcoinWidgetProvider.KEY_FINNHUB_KEY, "") ?: "")
        val brapiInput = keyField("Token brapi (B3)", keyPrefs.getString(BitcoinWidgetProvider.KEY_BRAPI_TOKEN, "") ?: "")
        fun saveKeys() {
            keyPrefs.edit()
                .putString(BitcoinWidgetProvider.KEY_FINNHUB_KEY, finnhubInput.text.toString().trim())
                .putString(BitcoinWidgetProvider.KEY_BRAPI_TOKEN, brapiInput.text.toString().trim())
                .apply()
        }

        val needsExactPermission = !BitcoinWidgetProvider.canUseExactAlarms(this)
        val needsBatteryExemption = Build.VERSION.SDK_INT >= 23 &&
            !(getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(4), dp(22), dp(8))
            addView(sectionTitle("Intervalo de atualização", 4))
            addView(intervalGroup)
            if (needsExactPermission) {
                addView(hintLink("⚠ Permitir \"Alarmes e lembretes\" para atualizar no horário exato") {
                    if (Build.VERSION.SDK_INT >= 31) {
                        startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
                    }
                })
            }
            if (needsBatteryExemption) {
                addView(hintLink("⚠ Desativar a otimização de bateria para este app") {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                })
            }
            addView(sectionTitle("Criar alerta de preço ($selectedCurrency)", 18))
            addView(inputContainer)
            addView(sectionTitle("Disparar alerta quando $selectedSymbol estiver:", 12))
            addView(conditionGroup)
            addView(TextView(this@AlarmSettingsActivity).apply {
                text = "O alerta será acionado quando a condição escolhida for atendida."
                textSize = 11f
                setTextColor(Color.DKGRAY)
                setPadding(0, dp(5), 0, 0)
            })
            addView(sectionTitle("Fontes de reserva (opcional)", 18))
            addView(TextView(this@AlarmSettingsActivity).apply {
                text = "Usadas só se o Yahoo Finance falhar. Chave grátis em finnhub.io e brapi.dev."
                textSize = 11f
                setTextColor(Color.DKGRAY)
                setPadding(0, 0, 0, dp(6))
            })
            addView(finnhubInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(brapiInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Configurações de $selectedSymbol")
            .setView(ScrollView(this).apply { addView(content) })
            .setPositiveButton("Salvar", null)
            .setNeutralButton("Remover alarme") { _, _ ->
                saveKeys()
                alarmPrefs.edit().putBoolean(KEY_ACTIVE, false).apply()
                settingsPrefs.edit().putInt(BitcoinWidgetProvider.KEY_INTERVAL, intervalGroup.checkedRadioButtonId.takeIf { it in intervals } ?: 15).apply()
                BitcoinWidgetProvider.scheduleUpdates(this, widgetId, immediate = true)
                Toast.makeText(this, "Alarme removido e configurações salvas", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancelar") { _, _ -> finish() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim().replace(",", "")
                val target = if (raw.isBlank()) null else raw.toDoubleOrNull()
                if (raw.isNotBlank() && (target == null || target <= 0.0 || !target.isFinite())) {
                    input.error = "Digite um valor válido em $selectedCurrency"
                    return@setOnClickListener
                }
                saveKeys()
                val condition = when (conditionGroup.checkedRadioButtonId) {
                    above.id -> ABOVE
                    below.id -> BELOW
                    else -> EQUAL
                }
                alarmPrefs.edit()
                    .putBoolean(KEY_ACTIVE, target != null)
                    .putString(KEY_TARGET, target?.toString() ?: "")
                    .putString(KEY_CONDITION, condition)
                    .putString("alarm_symbol", selectedSymbol)
                    .apply()
                settingsPrefs.edit()
                    .putInt(BitcoinWidgetProvider.KEY_INTERVAL, intervalGroup.checkedRadioButtonId.takeIf { it in intervals } ?: 15)
                    .apply()
                BitcoinWidgetProvider.scheduleUpdates(this, widgetId, immediate = true)
                Toast.makeText(this, if (target == null) "Atualização salva; alarme desativado" else "Configurações e alarme salvos", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                finish()
            }
        }
        dialog.setOnCancelListener { finish() }
        dialog.show()
    }
}