package com.example.btcusdwidget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7101)
        }
        showAlarmDialog()
    }

    private fun showAlarmDialog() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val input = EditText(this).apply {
            hint = "Ex.: 100000"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setSingleLine(true)
            setText(prefs.getString(KEY_TARGET, ""))
            setSelectAllOnFocus(true)
        }

        val equal = RadioButton(this).apply { id = 1; text = "Igual a" }
        val above = RadioButton(this).apply { id = 2; text = "Maior que" }
        val below = RadioButton(this).apply { id = 3; text = "Menor que" }
        val group = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            addView(equal)
            addView(above)
            addView(below)
            check(when (prefs.getString(KEY_CONDITION, EQUAL)) {
                ABOVE -> above.id
                BELOW -> below.id
                else -> equal.id
            })
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(group)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Alarme de preço BTC/USD")
            .setMessage("Avise quando o Bitcoin atingir a condição escolhida (valor em dólares).")
            .setView(content)
            .setPositiveButton("Salvar alarme", null)
            .setNeutralButton("Remover alarme") { _, _ ->
                prefs.edit().putBoolean(KEY_ACTIVE, false).apply()
                Toast.makeText(this, "Alarme removido", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancelar") { _, _ -> finish() }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val target = input.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (target == null || target <= 0.0) {
                    input.error = "Informe um valor válido em dólares"
                    return@setOnClickListener
                }
                val condition = when (group.checkedRadioButtonId) {
                    above.id -> ABOVE
                    below.id -> BELOW
                    else -> EQUAL
                }
                prefs.edit()
                    .putBoolean(KEY_ACTIVE, true)
                    .putString(KEY_TARGET, target.toString())
                    .putString(KEY_CONDITION, condition)
                    .apply()
                Toast.makeText(this, "Alarme de BTC/USD salvo", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                finish()
            }
        }
        dialog.setOnCancelListener { finish() }
        dialog.show()
    }
}