package com.hamada.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** ودن حمادة: التعرف على الكلام بالعربي المصري. */
class SpeechHelper(private val ctx: Context, private val cb: Callback) : RecognitionListener {

    interface Callback {
        fun onListening()
        fun onLevel(level: Float)
        fun onPartial(text: String)
        fun onResult(text: String)
        fun onSpeechError(msg: String)
    }

    private var rec: SpeechRecognizer? = null
    var isListening = false
        private set
    var lastError = 0
        private set

    /** بنختار محرك جوجل بالاسم، عشان لما حمادة يبقى المساعد الأساسي المحرك الافتراضي بيتغير. */
    private fun create(): SpeechRecognizer? {
        val services = ctx.packageManager
            .queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .filter { it.serviceInfo.packageName != ctx.packageName }
        val pick = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
            ?: services.firstOrNull { it.serviceInfo.packageName == "com.google.android.tts" }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google") }
            ?: services.firstOrNull()
            ?: return null
        return SpeechRecognizer.createSpeechRecognizer(
            ctx, ComponentName(pick.serviceInfo.packageName, pick.serviceInfo.name)
        ).also { it.setRecognitionListener(this) }
    }

    fun start() {
        if (rec == null) rec = create()
        val r = rec ?: run {
            cb.onSpeechError("مفيش خدمة تعرّف على الصوت. نزّل تطبيق Google من المتجر.")
            return
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ar-EG")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        }
        isListening = true
        try {
            r.startListening(i)
        } catch (e: Exception) {
            isListening = false
            reset()
            cb.onSpeechError("المايك مش متاح دلوقتي.")
        }
    }

    fun stop() { rec?.stopListening() }

    fun cancel() {
        isListening = false
        rec?.cancel()
    }

    private fun reset() {
        rec?.destroy()
        rec = null
    }

    fun destroy() {
        isListening = false
        reset()
    }

    override fun onReadyForSpeech(params: Bundle?) = cb.onListening()
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) = cb.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() { cb.onLevel(0f) }
    override fun onEvent(eventType: Int, params: Bundle?) {}

    override fun onError(error: Int) {
        isListening = false
        lastError = error
        val msg = when (error) {
            SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "مسمعتكش كويس، دوس وقول تاني."
            SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "النت فاصل، مقدرتش أسمعك."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "محتاج إذن المايك."
            SpeechRecognizer.ERROR_AUDIO -> "في مشكلة في المايك."
            else -> "حصلت مشكلة في السمع، جرب تاني."
        }
        if (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
            error == SpeechRecognizer.ERROR_SERVER) reset()
        cb.onSpeechError(msg)
    }

    override fun onResults(results: Bundle?) {
        isListening = false
        val t = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
        if (t.isEmpty()) cb.onSpeechError("مسمعتش حاجة.") else cb.onResult(t)
    }

    override fun onPartialResults(partialResults: Bundle?) {
        val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if (t.isNotBlank()) cb.onPartial(t)
    }
}
