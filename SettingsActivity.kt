package com.hamada.assistant

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {

    private lateinit var apiKey: EditText
    private lateinit var model: EditText
    private lateinit var userName: EditText
    private lateinit var swSpeak: Switch
    private lateinit var swBackground: Switch
    private lateinit var rate: SeekBar
    private lateinit var rateLabel: TextView

    // السرعة من 0.5 لـ 2.0 (SeekBar من 0 لـ 15)
    private fun rateFromProgress(p: Int) = 0.5f + p * 0.1f
    private fun progressFromRate(r: Float) = ((r - 0.5f) / 0.1f + 0.5f).toInt().coerceIn(0, 15)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        apiKey = findViewById(R.id.apiKey)
        model = findViewById(R.id.model)
        userName = findViewById(R.id.userName)
        swSpeak = findViewById(R.id.swSpeak)
        swBackground = findViewById(R.id.swBackground)
        rate = findViewById(R.id.rate)
        rateLabel = findViewById(R.id.rateLabel)

        apiKey.setText(Prefs.apiKey(this))
        model.setText(Prefs.model(this))
        userName.setText(Prefs.userName(this))
        swSpeak.isChecked = Prefs.speak(this)
        swBackground.isChecked = Prefs.background(this)
        rate.progress = progressFromRate(Prefs.speechRate(this))
        updateRateLabel()
        rate.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) = updateRateLabel()
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })

        findViewById<Button>(R.id.btnGetKey).setOnClickListener {
            open(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey")))
        }
        findViewById<Button>(R.id.btnTest).setOnClickListener { testKey(it as Button) }
        findViewById<Button>(R.id.btnAssistant).setOnClickListener {
            if (!open(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))) {
                open(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS))
            }
        }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { askBattery() }
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            save()
            Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun updateRateLabel() {
        rateLabel.text = "سرعة الكلام: ${String.format(java.util.Locale.US, "%.1f", rateFromProgress(rate.progress))}x"
    }

    private fun save() {
        Prefs.edit(this) {
            putString("api_key", apiKey.text.toString().trim())
            putString("model", model.text.toString().trim())
            putString("name", userName.text.toString().trim())
            putBoolean("speak", swSpeak.isChecked)
            putBoolean("bg", swBackground.isChecked)
            putFloat("rate", rateFromProgress(rate.progress))
        }
        if (swBackground.isChecked) HamadaService.start(this) else HamadaService.stop(this)
    }

    private fun testKey(btn: Button) {
        save()
        btn.isEnabled = false
        btn.text = "بيجرب..."
        Thread {
            val msg = try {
                val r = GeminiClient(this).ask("قول أهلاً في جملة قصيرة")
                "شغال! حمادة بيقول: ${r.text}"
            } catch (e: Exception) {
                e.message ?: "مش شغال"
            }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                btn.isEnabled = true
                btn.text = "جرّب المفتاح"
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    @SuppressLint("BatteryLife")
    private fun askBattery() {
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, "تمام، حمادة مسموحله يفضل شغال", Toast.LENGTH_SHORT).show()
            return
        }
        if (!open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))) {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun open(i: Intent): Boolean = try {
        startActivity(i); true
    } catch (e: Exception) {
        false
    }
}
