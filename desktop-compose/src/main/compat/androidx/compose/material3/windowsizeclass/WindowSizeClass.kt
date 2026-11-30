package androidx.compose.material3.windowsizeclass

import androidx.compose.runtime.Composable

/**
 * WindowSizeClass Material3 → calcul desktop depuis la taille de la fenêtre
 * (LocalConfiguration tenu à jour par le host desktop). Mêmes seuils Material :
 * Compact < 600 dp, Medium 600-839, Expanded ≥ 840.
 */
enum class WindowWidthSizeClass { Compact, Medium, Expanded }

enum class WindowHeightSizeClass { Compact, Medium, Expanded }

@Composable
fun currentWidthClass(): WindowWidthSizeClass {
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    return fromWidthDp(conf.screenWidthDp)
}

fun fromWidthDp(dp: Int): WindowWidthSizeClass = when {
    dp < 600 -> WindowWidthSizeClass.Compact
    dp < 840 -> WindowWidthSizeClass.Medium
    else -> WindowWidthSizeClass.Expanded
}

fun fromHeightDp(dp: Int): WindowHeightSizeClass = when {
    dp < 480 -> WindowHeightSizeClass.Compact
    dp < 900 -> WindowHeightSizeClass.Medium
    else -> WindowHeightSizeClass.Expanded
}

@Composable
fun calculateWindowSizeClass(activity: android.content.Context): WindowWidthSizeClass = currentWidthClass()

@RequiresOptIn(level = RequiresOptIn.Level.ERROR)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
annotation class ExperimentalMaterial3WindowSizeClassApi

