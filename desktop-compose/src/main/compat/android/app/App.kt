package android.app

import android.content.Context
import android.content.Intent
import android.os.IBinder

typealias Application = android.content.Application
typealias Activity = android.content.Activity


/** Service Android → no-op desktop (pas de service au premier plan). */
open class Service : Context() {
    open fun onBind(intent: Intent): IBinder? = null
    open fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY
    open fun onDestroy() {}
    fun stopSelf() {}
    companion object { const val START_NOT_STICKY = 1 }
}

/** NotificationChannel → no-op desktop. */
class NotificationChannel(id: String?, name: CharSequence?, importance: Int) {
    var description: String = ""
}

/** Notification.Builder → no-op desktop. */
class Notification {
    class Builder(context: Context, channel: String?) {
        fun setSmallIcon(res: Int): Builder = this
        fun setContentTitle(title: CharSequence): Builder = this
        fun setContentText(text: CharSequence): Builder = this
        fun setOngoing(ongoing: Boolean): Builder = this
        fun setOnlyAlertOnce(once: Boolean): Builder = this
        fun setCategory(cat: String): Builder = this
        fun setVisibility(v: Int): Builder = this
        fun setContentIntent(pi: android.app.PendingIntent): Builder = this
        fun setStyle(style: Style): Builder = this
        fun build(): Notification = Notification()
    }
    class BigTextStyle {
        fun bigText(text: CharSequence): BigTextStyle = this
    }
    open class Style
}

object NotificationManager {
    const val IMPORTANCE_LOW: Int = 0
    const val IMPORTANCE_DEFAULT: Int = 3
    fun createNotificationChannel(channel: NotificationChannel) {}
    fun notify(id: Int, n: Notification) {}
    fun areNotificationsEnabled(): Boolean = false
    fun cancel(id: Int) {}
}

/** PendingIntent → no-op desktop. */
class PendingIntent private constructor() {
    companion object {
        const val FLAG_IMMUTABLE = 0x4000000
        const val FLAG_UPDATE_CURRENT = 0x08000000
        @JvmStatic fun getActivity(context: Context, code: Int, intent: Intent, flags: Int): PendingIntent = PendingIntent()
    }
}

/** ActivityManager → état mémoire (best-effort desktop). */
class ActivityManager {
    val isLowRamDevice: Boolean get() = Runtime.getRuntime().maxMemory() < 512L * 1024 * 1024
    class MemoryInfo {
        var lowMemory: Boolean = false
        var availMem: Long = Runtime.getRuntime().freeMemory()
    }
    fun getMemoryInfo(out: MemoryInfo) {
        out.lowMemory = false
        out.availMem = Runtime.getRuntime().freeMemory()
    }
}

/** PowerManager → jamais en économie d'énergie sur desktop. */
class PowerManager {
    val isPowerSaveMode: Boolean get() = false
    class WakeLock {
        val isHeld: Boolean get() = false
        fun acquire(ms: Long) {}
        fun release() {}
    }
    fun newWakeLock(levelAndFlags: Int, tag: String): WakeLock = WakeLock()
    companion object { const val PARTIAL_WAKE_LOCK = 1 }
}

/** Toast → ZEphemeral de l'app si disponible, sinon stderr. */
object Toast {
    const val LENGTH_SHORT: Int = 0
    const val LENGTH_LONG: Int = 1
    @JvmStatic fun makeText(context: Context, text: CharSequence, duration: Int): android.widget.Toast {
        runCatching { com.zagent.app.ui.components.common.ZEphemeral.show(text.toString()) }
        return android.widget.Toast()
    }
}

