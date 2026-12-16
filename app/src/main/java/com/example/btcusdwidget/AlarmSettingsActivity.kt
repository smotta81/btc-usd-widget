package com.example.btcusdwidget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7101)
        }
        showSettingsDialog()
    }

    private fun roundedBackground(color: Int, stroke: Int = Color.TRANSPARENT) =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(10).toFloat()
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun showSettingsDialog() {
        val alarmPrefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val settingsPrefs = getSharedPreferences(BitcoinWidgetProvider.INTERVAL_PREFS, MODE_PRIVATE)

        val heading = TextView(this).apply {
            text = "Atualização da cotação"
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(8))
        }

        val intervalGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val intervals = listOf(1, 5, 15, 30)
        val currentInterval = settingsPrefs.getInt(BitcoinWidgetProvider.KEY_INTERVAL, 15)
        intervals.forEach { minutes ->
            val radio = RadioButton(this).apply {
                id = minutes
                text = "$minutes min"
                textSize = 12f
                setTextColor(Color.WHITE)
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.rgb(247, 147, 26))
                setPadding(dp(2), 0, dp(5), 0)
            }
            intervalGroup.addView(radio, RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        intervalGroup.check(currentInterval.takeIf { it in intervals } ?: 15)

        val alarmHeading = TextView(this).apply {
            text = "Alerta de preço (USD)"
            textSize = 15f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(8))
        }

        val dollarPrefix = TextView(this).apply {
            text = "$"
            textSize = 18f
            setTextColor(Color.rgb(247, 147, 26))
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            minWidth = dp(38)
        }
        val input = EditText(this).apply {
            hint = "Ex.: 100000.00"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 18f
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = null
            setText(alarmPrefs.getString(KEY_TARGET, "") ?: "")
            setSelectAllOnFocus(true)
        }
        val inputContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBackground(Color.rgb(42, 42, 42), Color.rgb(82, 82, 82))
            setPadding(dp(8), 0, dp(8), 0)
            addView(dollarPrefix, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
            addView(input, LinearLayout.LayoutParams(0, dp(48), 1f))
        }

        val conditionGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val equal = RadioButton(this).apply { id = 101; text = "Igual"; textSize = 12f; setTextColor(Color.WHITE) }
        val above = RadioButton(this).apply { id = 102; text = "Acima"; textSize = 12f; setTextColor(Color.WHITE) }
        val below = RadioButton(this).apply { id = 103; text = "Abaixo"; textSize = 12f; setTextColor(Color.WHITE) }
        listOf(equal, above, below).forEach { conditionGroup.addView(it) }
        conditionGroup.check(when (alarmPrefs.getString(KEY_CONDITION, EQUAL)) {
            ABOVE -> above.id
            BELOW -> below.id
            else -> equal.id
        })

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
            addView(heading)
            addView(intervalGroup)
            addView(alarmHeading)
            addView(inputContainer)
            addView(conditionGroup)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Configurações BTC/USD")
            .setView(content)
            .setPositiveButton("Salvar", null)
            .setNeutralButton("Remover alarme") { _, _ ->
                alarmPrefs.edit().putBoolean(KEY_ACTIVE, false).apply()
                settingsPrefs.edit().putInt(BitcoinWidgetProvider.KEY_INTERVAL, intervalGroup.checkedRadioButtonId.takeIf { it in intervals } ?: 15).apply()
                BitcoinWidgetProvider.scheduleUpdates(this, immediate = true)
                Toast.makeText(this, "Alarme removido e configurações salvas", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancelar") { _, _ -> finish() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = input.text.toString().trim().replace(',', '.')
                val target = if (raw.isBlank()) null else raw.toDoubleOrNull()
                if (raw.isNotBlank() && (target == null || target <= 0.0 || !target.isFinite())) {
                    input.error = "Digite um valor válido em dólares"
                    return@setOnClickListener
                }
                val condition = when (conditionGroup.checkedRadioButtonId) {
                    above.id -> ABOVE
                    below.id -> BELOW
                    else -> EQUAL
                }
                alarmPrefs.edit()
                    .putBoolean(KEY_ACTIVE, target != null)
                    .putString(KEY_TARGET, target?.toString() ?: "")
                    .putString(KEY_CONDITION, condition)
                    .apply()
                settingsPrefs.edit()
                    .putInt(BitcoinWidgetProvider.KEY_INTERVAL, intervalGroup.checkedRadioButtonId.takeIf { it in intervals } ?: 15)
                    .apply()
                BitcoinWidgetProvider.scheduleUpdates(this, immediate = true)
                Toast.makeText(this, if (target == null) "Atualização salva; alarme desativado" else "Configurações e alarme salvos", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                finish()
            }
        }
        dialog.setOnCancelListener { finish() }
        dialog.show()
    }
}