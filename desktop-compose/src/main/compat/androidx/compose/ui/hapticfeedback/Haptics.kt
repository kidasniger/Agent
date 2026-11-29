package androidx.compose.ui.hapticfeedback

val LocalHapticFeedback = androidx.compose.runtime.staticCompositionLocalOf<HapticFeedback> { HapticFeedback() }

class HapticFeedback {
    fun performHapticFeedback(type: HapticFeedbackType) {}
}

enum class HapticFeedbackType { LongPress, TextHandleMove }
