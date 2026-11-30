package androidx.core.view

/** WindowCompat / WindowInsetsCompat / WindowInsetsControllerCompat → no-op desktop. */
object WindowCompat {
    @JvmStatic fun setDecorFitsSystemWindows(window: Any?, fits: Boolean) {}
    @JvmStatic fun getInsetsController(window: Any?, view: android.view.View?): WindowInsetsControllerCompat? =
        WindowInsetsControllerCompat(null, null)
}

class WindowInsetsCompat {
    object Type {
        const val STATUS_BARS: Int = 1
        const val NAVIGATION_BARS: Int = 2
        const val SYSTEM_BARS: Int = 3
        const val IME: Int = 8
        const val DISPLAY_CUTOUT: Int = 16
        @JvmStatic fun statusBars(): Int = STATUS_BARS
        @JvmStatic fun navigationBars(): Int = NAVIGATION_BARS
        @JvmStatic fun systemBars(): Int = SYSTEM_BARS
        @JvmStatic fun ime(): Int = IME
    }
    companion object {
        @JvmStatic fun getCurrentWindowInsetsFromWindow(window: Any?): WindowInsetsCompat = WindowInsetsCompat()
    }
}

class WindowInsetsControllerCompat(window: Any?, insets: WindowInsetsCompat?) {
    var isAppearanceLightStatusBars: Boolean = true
        set(value) { field = value }
        get() = field
    var systemBarsBehavior: Int = 0
    fun show(types: Int) {}
    fun hide(types: Int) {}
    companion object {
        const val BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE = 1
        const val BEHAVIOR_DEFAULT = 0
    }
}
