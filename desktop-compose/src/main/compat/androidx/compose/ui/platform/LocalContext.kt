package androidx.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * LocalContext desktop → Application globale du portage (une seule instance,
 * comme Application Android). LocalConfiguration → dimensions fenêtre.
 */

val LocalContext = androidx.compose.runtime.compositionLocalOf<android.content.Context> {
    ZAgentDesktopContext
}

/** Contexte partagé de l'app desktop (initialisé par Main.kt). */
val ZAgentDesktopContext: android.content.Context = com.zagent.app.ZAgentApplication as android.content.Context

val LocalConfiguration = androidx.compose.runtime.compositionLocalOf<android.content.res.Configuration> {
    android.content.res.Configuration().apply {
        orientation = android.content.res.Configuration.ORIENTATION_PORTRAIT
        screenHeightDp = 800
        screenWidthDp = 480
    }
}

@Composable
fun rememberContext(): android.content.Context = LocalContext.current
