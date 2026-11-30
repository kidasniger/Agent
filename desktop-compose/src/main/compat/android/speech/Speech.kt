package android.speech

import android.content.Intent

/** SpeechRecognizer/RecognizerIntent → no-op desktop (pas de reconnaissance vocale). */
interface RecognitionListener {
    fun onReadyForSpeech(params: android.os.Bundle?) {}
    fun onBeginningOfSpeech() {}
    fun onRmsChanged(rmsdB: Float) {}
    fun onBufferReceived(buffer: ByteArray?) {}
    fun onEndOfSpeech() {}
    fun onError(error: Int) {}
    fun onResults(results: android.os.Bundle?) {}
    fun onPartialResults(partialResults: android.os.Bundle?) {}
    fun onEvent(eventType: Int, params: android.os.Bundle?) {}
}

class RecognizerIntent {
    companion object {
        const val ACTION_RECOGNIZE_SPEECH = "android.speech.action.RECOGNIZE_SPEECH"
        const val ACTION_WEB_SEARCH_SPEECH = "android.speech.action.WEB_SEARCH"
        const val EXTRA_LANGUAGE_MODEL = "android.speech.extras.LANGUAGE_MODEL"
        const val EXTRA_RESULTS = "android.speech.extras.RESULTS"
        const val EXTRA_PARTIAL_RESULTS = "android.speech.extras.PARTIAL_RESULTS"
        const val EXTRA_LANGUAGE = "android.speech.extras.LANGUAGE"
        const val EXTRA_ENABLE_FORMATTING = "android.speech.extras.EXTRA_ENABLE_FORMATTING"
        const val RESULTS_RECOGNITION = "android.speech.extras.RESULTS_RECOGNITION"
        const val LANGUAGE_MODEL_FREE_FORM = "free_form"
        const val LANGUAGE_MODEL_WEB_SEARCH = "web_search"
    }
}

class SpeechRecognizer private constructor() {
    fun setRecognitionListener(l: RecognitionListener) {}
    fun startListening(i: Intent) {}
    fun stopListening() {}
    fun cancel() {}
    fun destroy() {}
    companion object {
        const val RESULTS_RECOGNITION = "android.speech.extras.RESULTS_RECOGNITION"
        const val ERROR_NO_MATCH = 5
        const val ERROR_SPEECH_TIMEOUT = 6
        const val ERROR_INSUFFICIENT_PERMISSIONS = 9
        const val ERROR_AUDIO = 3
        const val ERROR_NETWORK = 2
        const val ERROR_RECOGNIZER_BUSY = 8
        @JvmStatic fun isRecognitionAvailable(ctx: android.content.Context): Boolean = false
        @JvmStatic fun createSpeechRecognizer(ctx: android.content.Context): SpeechRecognizer = SpeechRecognizer()
    }
}
