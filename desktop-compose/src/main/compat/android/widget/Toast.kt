package android.widget

/** Toast Android → message éphémère de l'app. */
class Toast {
    fun show() {}
}

class KeyEvent {
    companion object {
        const val KEYCODE_NUMPAD_ENTER = 160
        const val KEYCODE_ENTER = 66
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_BACK = 4
    }
}

class MotionEvent {
    companion object { const val ACTION_DOWN = 0; const val ACTION_UP = 1 }
}

class View {
    fun onScreenUpdated() {}
    fun requestFocus(): Boolean = true
    val context: android.content.Context = android.content.Context()
    fun setTextSize(size: Float) {}
}
