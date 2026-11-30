package android.provider

/** Settings Android → no-op desktop. */
object Settings {
    object Global {
        const val ANIMATOR_DURATION_SCALE = "animator_duration_scale"
        @JvmStatic fun getFloat(resolver: android.content.ContentResolver, name: String, def: Float): Float = 1f
    }
    object Secure {
        const val ENABLED_ACCESSIBILITY_SERVICES = "enabled_accessibility_services"
        @JvmStatic fun getString(resolver: android.content.ContentResolver, name: String): String? = null
    }
    const val ACTION_MANAGE_UNKNOWN_APP_SOURCES = "android.settings.action.MANAGE_UNKNOWN_APP_SOURCES"
    const val ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS"
}


object OpenableColumns {
    const val DISPLAY_NAME: String = "_display_name"
    const val SIZE: String = "_size"
}
