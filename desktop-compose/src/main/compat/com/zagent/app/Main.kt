package com.zagent.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.zagent.app.ui.theme.ThemeMode
import com.zagent.app.ui.theme.echelleAnimationsSysteme
import com.zagent.app.ui.theme.ZAgentTheme
import com.zagent.app.ui.theme.StylePresetIds
import java.time.Duration
import java.time.LocalTime
import kotlinx.coroutines.delay

/**
 * Point d'entrée desktop de ZAgent — reprend la composition de MainActivity
 * (dépôt Android CodeAgent) sans modification de l'arbre d'UI :
 * EntréeApplication → SurfaceBackground → AppRoot (ZNavHost + overlays +
 * FloatingTabBar), précédée de l'onboarding.
 *
 * Les préférences système Android (splash, langue, locales, orientation)
 * deviennent des no-op desktop ; la taille de fenêtre remplace la classe
 * de taille d'écran (Expanded sur une fenêtre 1280 dp).
 */

/** Application desktop unique (injectée dans MainViewModel comme sur Android). */
val ZAgentDesktopApp: android.content.Application = com.zagent.app.ZAgentApplication

fun main() = application {
    com.zagent.app.ZAgentApplication.init()
    androidx.work.WorkerRegistry.register<com.zagent.app.update.UpdateDownloadWorker> { ctx, params ->
        com.zagent.app.update.UpdateDownloadWorker(ctx, params)
    }
    com.zagent.app.StringsTable.Langue.isEnglish = java.util.Locale.getDefault().language == "en"

    val activity = androidx.activity.ComponentActivity()
    val windowState = rememberWindowState(size = DpSize(1280.dp, 800.dp))

    // Le ViewModel de l'app, construit par le conteneur desktop (di/)
    // et exposé au shim viewModels() de MainActivity.
    val viewModel = remember {
        com.zagent.app.di.desktopMainViewModel().also {
            com.zagent.app.ZAgentDesktopViewModelHolder.viewModel = it
        }
    }

    Window(
        onCloseRequest = ::exitApplication,
        state = windowState,
        title = "ZAgent",
        icon = com.zagent.app.util.desktopIcon()
    ) {
        // MainActivity (copie Android) : onCreate → setContent ; ici la même
        // composition, sans splash système ni locales appcompat.
        MainContent(viewModel)
    }
}

@Composable
private fun MainContent(viewModel: com.zagent.app.ui.viewmodel.MainViewModel) {
    val systemDark = isSystemInDarkTheme()
    var scheduleTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(viewModel.themeMode, viewModel.scheduledDarkTime, viewModel.scheduledLightTime) {
        if (viewModel.themeMode == ThemeMode.SCHEDULED) {
            while (true) {
                delay(millisUntilNextScheduledChange(viewModel.scheduledDarkTime, viewModel.scheduledLightTime))
                scheduleTick++
            }
        }
    }
    val settings = viewModel.settingsManager
    val dark = when (viewModel.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SCHEDULED -> {
            scheduleTick
            isWithinScheduledDarkPeriod(viewModel.scheduledDarkTime, viewModel.scheduledLightTime)
        }
    }
    val reduceMotion = viewModel.reduceAnimations || echelleAnimationsSysteme(android.content.Context()) == 0f
    ZAgentTheme(
        darkTheme = dark,
        stylePreset = if (settings.stylePresetId == StylePresetIds.CUSTOM) settings.styleBasePresetId else settings.stylePresetId,
        oledBlack = viewModel.oledBlack,
        dynamicColors = viewModel.dynamicSystemColors,
        cornerRadius = viewModel.cornerRadius,
        fontFamilyId = viewModel.fontFamilyId,
        fontScale = viewModel.fontScale,
        densityScale = viewModel.densityScale,
        reduceMotion = reduceMotion,
        hapticLevel = viewModel.hapticLevel
    ) {
        com.zagent.app.ui.screens.EntreeApplication(reduceMotion = reduceMotion) {
            com.zagent.app.MainRootDesktop(viewModel, dark)
        }
    }
}

/** AppRoot de MainActivity, la classe de taille fenêtre desktop (Expanded). */
@Composable
internal fun MainRootDesktop(viewModel: com.zagent.app.ui.viewmodel.MainViewModel, dark: Boolean) {
    com.zagent.app.AppRoot(
        viewModel = viewModel,
        darkTheme = dark,
        widthSizeClass = androidx.compose.material3.windowsizeclass.WindowWidthSizeClass.Expanded
    )
}

private fun millisUntilNextScheduledChange(darkStart: String, lightStart: String): Long {
    fun parse(value: String, fallback: LocalTime): LocalTime =
        runCatching { LocalTime.parse(value) }.getOrDefault(fallback)
    val dark = parse(darkStart, LocalTime.of(19, 0))
    val light = parse(lightStart, LocalTime.of(7, 0))
    if (dark == light) return Duration.ofHours(24).toMillis()
    val now = java.time.LocalDateTime.now()
    val darkNow = isWithinScheduledDarkPeriod(darkStart, lightStart)
    val target = if (darkNow) light else dark
    var next = now.toLocalDate().atTime(target)
    if (!next.isAfter(now)) next = next.plusDays(1)
    return Duration.between(now, next).toMillis().coerceAtLeast(1_000L)
}

private fun isWithinScheduledDarkPeriod(darkStart: String, lightStart: String): Boolean {
    fun parse(value: String, fallback: LocalTime): LocalTime =
        runCatching { LocalTime.parse(value) }.getOrDefault(fallback)
    val now = LocalTime.now()
    val dark = parse(darkStart, LocalTime.of(19, 0))
    val light = parse(lightStart, LocalTime.of(7, 0))
    return if (dark == light) false
    else if (dark.isAfter(light)) now >= dark || now < light
    else now >= dark && now < light
}
