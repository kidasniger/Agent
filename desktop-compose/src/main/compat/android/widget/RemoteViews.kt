package android.widget

/** RemoteViews Android (widgets d'accueil) → no-op desktop. API conservée. */
class RemoteViews(packageName: String, layoutId: Int) {
    fun setTextViewText(viewId: Int, text: CharSequence?) {}
    fun setOnClickPendingIntent(viewId: Int, intent: android.app.PendingIntent) {}
    fun setImageViewResource(viewId: Int, resId: Int) {}
    fun setViewVisibility(viewId: Int, visibility: Int) {}
    fun setChronometer(viewId: Int, base: Long, format: String?, started: Boolean) {}
    fun setTextColor(viewId: Int, color: Int) {}
    fun setProgressBar(viewId: Int, max: Int, progress: Int, indeterminate: Boolean) {}
}
