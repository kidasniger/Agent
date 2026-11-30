package android.speech.tts

import android.content.Context

abstract class UtteranceProgressListener {
    abstract fun onStart(utteranceId: String?)
    open fun onDone(utteranceId: String?) {}
    open fun onError(utteranceId: String?) {}
    open fun onStop(utteranceId: String?, interrupted: Boolean) {}
}

/** TextToSpeech Android → desktop : no-op. API conservée pour l'app. */
class TextToSpeech(context: Context?, listener: OnInitListener?) {
    fun interface OnInitListener { fun onInit(status: Int) }

    var language: java.util.Locale = java.util.Locale.getDefault()
    var isReady: Boolean = false

    fun setLanguage(loc: java.util.Locale): Int = LANG_NOT_SUPPORTED
    fun setSpeechRate(rate: Float): Int = SUCCESS
    fun setPitch(pitch: Float): Int = SUCCESS
    fun speak(text: String, queueMode: Int, params: HashMap<String, String>?, utteranceId: String?): Int = SUCCESS
    fun stop(): Int = SUCCESS
    fun shutdown() {}
    fun setOnUtteranceProgressListener(l: UtteranceProgressListener) {}
    fun isSpeaking(): Boolean = false

    companion object {
        const val SUCCESS = 0
        const val QUEUE_FLUSH = 0
        const val QUEUE_ADD = 1
        const val LANG_NOT_SUPPORTED = -1
        const val LANG_AVAILABLE = 0
        const val ERROR = -1
    }
}
