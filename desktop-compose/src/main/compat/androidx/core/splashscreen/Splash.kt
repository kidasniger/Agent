package androidx.core.splashscreen

/** SplashScreen Android → no-op desktop (EntreeApplication gère le fondu). */
class SplashScreen internal constructor()

/** Extension « installSplashScreen() » telle qu'importée par MainActivity. */
fun android.content.Activity.installSplashScreen(): SplashScreen = SplashScreen()

