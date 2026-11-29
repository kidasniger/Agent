package androidx.compose.ui.viewinterop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier

/**
 * AndroidView → InteropView desktop. La fabrique crée la « vue » (TerminalView
 * du portage) et update la rafraîchit. Le rendu réel du terminal est assuré
 * par com.termux.view.TerminalCanvas ; ce composable reste compatible avec
 * tout autre vue à contenu Canvas.
 */
@Composable
fun <T : Any> AndroidView(
    modifier: Modifier = Modifier,
    factory: (android.content.Context) -> T,
    update: (T) -> Unit = {},
    onRelease: (T) -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = remember { factory(context) }
    androidx.compose.runtime.LaunchedEffect(view) { update(view) }
    androidx.compose.runtime.DisposableEffect(view) {
        onDispose { onRelease(view) }
    }
    // Le rendu propre à chaque vue est branché ici (TerminalCanvas pour le
    // terminal) ; les autres vues ont un rendu vide sur desktop.
    if (view is com.termux.view.TerminalView) {
        com.termux.view.TerminalCanvas(view = view, modifier = modifier)
    }
}
