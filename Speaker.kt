package com.hamada.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/** صوت حمادة (Text-to-Speech بالعربي المصري). */
class Speaker(ctx: Context) : TextToSpeech.OnInitListener {
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = HashMap<String, () -> Unit>()
    private var ready = false
    private var failed = false
    private var pending: Triple<String, Float, () -> Unit>? = null
    private val tts = TextToSpeech(ctx.applicationContext, this)

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            failed = true
            pending?.let { pend -> val d = pend.third; main.post { d() } }
            pending = null
            return
        }
        val r = tts.setLanguage(Locale("ar", "EG"))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            tts.setLanguage(Locale("ar"))
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finish(utteranceId)
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finish(utteranceId)
            override fun onError(utteranceId: String?, errorCode: Int) = finish(utteranceId)
        })
        ready = true
        pending?.let { (t, rate, done) -> main.post { speak(t, rate, done) } }
        pending = null
    }

    private fun finish(id: String?) {
        if (id == null) return
        main.post { synchronized(callbacks) { callbacks.remove(id) }?.invoke() }
    }

    fun speak(text: String, rate: Float, done: () -> Unit) {
        if (failed) { done(); return }
        if (!ready) { pending = Triple(text, rate, done); return }
        tts.setSpeechRate(rate)
        val id = UUID.randomUUID().toString()
        synchronized(callbacks) { callbacks[id] = done }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.ERROR) finish(id)
    }

    fun stop() {
        synchronized(callbacks) { callbacks.clear() }
        pending = null
        if (ready) tts.stop()
    }

    fun shutdown() {
        stop()
        tts.shutdown()
    }
}
