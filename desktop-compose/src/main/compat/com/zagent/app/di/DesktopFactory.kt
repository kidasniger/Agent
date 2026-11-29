package com.zagent.app.di


import com.zagent.app.ui.viewmodel.MainViewModel

/**
 * Construction desktop du MainViewModel (remplace `by viewModels()` Android).
 * AppContainer est le conteneur d'origine du dépôt Android, réutilisé tel quel.
 */
fun desktopMainViewModel(): MainViewModel {
    val app = com.zagent.app.ZAgentDesktopApp
    return MainViewModel(app)
}
