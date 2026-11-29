package androidx.compose.foundation.layout

import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.unit.dp

/**
 * Insets Android (statusBars/navigationBars/ime) → 0 sur desktop.
 * L'app utilise 92 fois ces paddings ; la fenêtre desktop n'a pas de barres
 * système, donc les modificateurs sont des no-op identiques (this).
 */

fun Modifier.statusBarsPadding(): Modifier = this

fun Modifier.navigationBarsPadding(): Modifier = this

fun Modifier.imePadding(): Modifier = this

fun Modifier.systemBarsPadding(): Modifier = this

fun Modifier.displayCutoutPadding(): Modifier = this

@Suppress("unused")
private val unusedDp = 0.dp
