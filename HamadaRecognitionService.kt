package com.hamada.assistant.assist

import android.content.Intent
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/**
 * أندرويد بيشترط إن المساعد يكون عنده خدمة تعرّف على الكلام.
 * حمادة نفسه بيستخدم محرك جوجل مباشرة (شوف SpeechHelper)، فدي مجرد خدمة شكلية.
 */
class HamadaRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        try { listener?.error(SpeechRecognizer.ERROR_CLIENT) } catch (ignored: Exception) {}
    }
    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
