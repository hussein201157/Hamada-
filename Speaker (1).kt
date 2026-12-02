package com.hamada.assistant

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.UUID

/** صوت حمادة (Text-to-Speech بالعربي). */
class Speaker(ctx: Context, private val onReady: (() -> Unit)? = null) : TextToSpeech.OnInitListener {
    private val appCtx = ctx.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val callbacks = HashMap<String, () -> Unit>()
    private var ready = false
    private var failed = false
    private var pending: Triple<String, Float, () -> Unit>? = null
    private val tts = TextToSpeech(appCtx, this)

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
        main.post { onReady?.invoke() }
        pending?.let { (t, rate, done) -> main.post { speak(t, rate, done) } }
        pending = null
    }

    /** أسماء الأصوات العربية المتاحة على الموبايل. */
    fun arabicVoices(): List<String> {
        if (!ready) return emptyList()
        return try {
            (tts.voices ?: emptySet()).filter { it.locale.language == "ar" }.map { it.name }.sorted()
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun applyVoice() {
        val name = Prefs.voice(appCtx)
        if (name.isEmpty()) return
        try {
            tts.voices?.firstOrNull { it.name == name }?.let { tts.voice = it }
        } catch (e: Exception) {
            // نسيب الصوت الافتراضي
        }
    }

    private fun finish(id: String?) {
        if (id == null) return
        main.post { synchronized(callbacks) { callbacks.remove(id) }?.invoke() }
    }

    fun speak(text: String, rate: Float, done: () -> Unit) {
        if (failed) { done(); return }
        if (!ready) { pending = Triple(text, rate, done); return }
        applyVoice()
        tts.setSpeechRate(rate)
        tts.setPitch(Prefs.pitch(appCtx))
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
