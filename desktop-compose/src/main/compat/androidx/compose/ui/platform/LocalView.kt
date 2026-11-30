package androidx.compose.ui.platform

import androidx.compose.runtime.staticCompositionLocalOf

/** LocalView desktop → équivalent inactif (ZHaptics le consomme). */
val LocalView = staticCompositionLocalOf<android.view.View> { android.view.View() }
