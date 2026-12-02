package com.hamada.assistant

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private fun sp(c: Context): SharedPreferences =
        c.getSharedPreferences("hamada_prefs", Context.MODE_PRIVATE)

    fun apiKey(c: Context): String = sp(c).getString("api_key", "").orEmpty().trim()
    fun model(c: Context): String = sp(c).getString("model", "").orEmpty().trim()
    fun userName(c: Context): String = sp(c).getString("name", "").orEmpty().trim()
    fun speechRate(c: Context): Float = sp(c).getFloat("rate", 1.0f)
    fun background(c: Context): Boolean = sp(c).getBoolean("bg", true)
    fun speak(c: Context): Boolean = sp(c).getBoolean("speak", true)

    fun wake(c: Context): Boolean = sp(c).getBoolean("wake", true)
    fun voice(c: Context): String = sp(c).getString("voice", "").orEmpty()
    fun pitch(c: Context): Float = sp(c).getFloat("pitch", 0.8f)

    fun edit(c: Context, block: SharedPreferences.Editor.() -> Unit) {
        val e = sp(c).edit()
        e.block()
        e.apply()
    }
}
