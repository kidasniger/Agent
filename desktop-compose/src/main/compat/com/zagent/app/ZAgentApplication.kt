package com.zagent.app

import android.content.Application

/**
 * Application desktop de ZAgent — l'équivalent de l'Application Android.
 * Initialisée par Main.kt avant la composition.
 */
object ZAgentApplication : Application() {
    @Volatile var initialized: Boolean = false

    fun init() {
        if (!initialized) {
            initialized = true
        }
    }
}

/** Détenteur global du MainViewModel desktop (remplace by viewModels()). */
object ZAgentDesktopViewModelHolder {
    @Volatile var viewModel: Any? = null
}
