package android.view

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

open class View(val ctx: android.content.Context? = null) {
    open fun onScreenUpdated() {}
    open fun requestFocus(): Boolean = true
    open fun setTextSize(size: Float) {}
    fun postDelayed(r: Runnable, ms: Long): Boolean = true
    fun post(r: Runnable): Boolean = true
    fun invalidate() {}
    fun measure(widthSpec: Int, heightSpec: Int) {}
    fun layout(l: Int, t: Int, r: Int, b: Int) {}
    fun draw(canvas: android.graphics.Canvas?) {}
    fun setLayerType(layerType: Int, paint: android.graphics.Paint?) {}
    open fun setBackgroundColor(color: Int) {}
    val width: Int get() = 0
    val height: Int get() = 0
    val handler: android.os.Handler get() = android.os.Handler()
    open val context: android.content.Context get() = ctx ?: android.content.Context()

    companion object {
        const val VISIBLE = 0
        const val INVISIBLE = 4
        const val GONE = 8

        const val LAYER_TYPE_NONE = 0
        const val LAYER_TYPE_SOFTWARE = 1
        const val LAYER_TYPE_HARDWARE = 2

    }

    object MeasureSpec {
        const val EXACTLY = 0
        const val AT_MOST = Int.MIN_VALUE
        const val UNSPECIFIED = 0x40000000
        @JvmStatic fun makeMeasureSpec(size: Int, mode: Int): Int = size or mode
        @JvmStatic fun getSize(spec: Int): Int = spec and 0x3FFFFFFF
        @JvmStatic fun getMode(spec: Int): Int = spec and 0xC0000000.toInt()
    }
}
