package android.appwidget

import android.content.Context
import android.content.Intent

/** AppWidget Android → no-op desktop (pas d'écran d'accueil). API conservée. */
open class AppWidgetManager {
    fun updateAppWidget(ids: IntArray, views: android.widget.RemoteViews?) {}
    fun updateAppWidget(id: Int, views: android.widget.RemoteViews?) {}
    companion object {
        @JvmStatic fun getInstance(context: Context): AppWidgetManager = AppWidgetManager()
        const val ACTION_APPWIDGET_UPDATE = "android.appwidget.action.APPWIDGET_UPDATE"
        const val EXTRA_APPWIDGET_IDS = "appWidgetIds"
    }
}

open class AppWidgetProvider {
    open fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {}
    open fun onEnabled(context: Context) {}
    open fun onDisabled(context: Context) {}
    open fun onReceive(context: Context, intent: Intent) {}
    open fun onDeleted(context: Context, appWidgetIds: IntArray) {}
}
