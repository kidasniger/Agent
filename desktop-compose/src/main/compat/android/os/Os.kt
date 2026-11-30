package android.os

/** Build.VERSION Android → constantes desktop : API récente, ABI x86_64. */
object Build {
    object VERSION_CODES {
        const val O: Int = 26
        const val P: Int = 28
        const val S: Int = 31
        const val TIRAMISU: Int = 33
    }
    object VERSION {
        const val SDK_INT: Int = 34
        val RELEASE: String = System.getProperty("os.name") ?: "desktop"
    }
    val SUPPORTED_ABIS: Array<String> = arrayOf(
        System.getProperty("os.arch") ?: "x86_64"
    )
    val MANUFACTURER: String = "ZAgent Desktop"
    val MODEL: String = "ZAgent Desktop (Windows)"
}

object SystemClock {
    @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
}

object Process {
    @JvmStatic fun killProcess(pid: Int) {
        runCatching { ProcessBuilder("kill", "-9", pid.toString()).start() }
    }
    @JvmStatic fun myPid(): Int = -1
}

/** Vibrator → no-op sur desktop (haptique absente). */
class VibrationEffect private constructor(val id: Int) {
    companion object {
        @JvmStatic fun createPredefined(effectId: Int): VibrationEffect = VibrationEffect(effectId)
        @JvmStatic fun createOneShot(ms: Long, amplitude: Int): VibrationEffect = VibrationEffect(0)
        val DEFAULT_AMPLITUDE: Int = -1
    }
}

class Vibrator {
    fun hasVibrator(): Boolean = false
    fun vibrate(effect: VibrationEffect) {}
    fun cancel() {}
}

/** VibratorManager (API 31+) → pas de vibreur sur desktop. */
class VibratorManager {
    val defaultVibrator: Vibrator get() = Vibrator()
}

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

object Looper {
    class Handler
    @JvmStatic fun getMainLooper(): Any = Any()
}

/** Handler Android → exécuteur sur l'EDT Swing. */
class Handler {
    constructor()
    constructor(looper: Any)
    fun post(r: Runnable): Boolean { javax.swing.SwingUtilities.invokeLater(r); return true }
    fun postDelayed(r: Runnable, ms: Long): Boolean {
        javax.swing.SwingUtilities.invokeLater { java.util.Timer().schedule(object : java.util.TimerTask() { override fun run() { r.run() } }, ms) }
        return true
    }
}

/** Bundle → carte (transport opaque). */
class Bundle {
    private val map = HashMap<String, Any?>()
    fun putString(k: String, v: String?) { map[k] = v }
    fun getString(k: String): String? = map[k] as? String
    fun putInt(k: String, v: Int) { map[k] = v }
    fun putBoolean(k: String, v: Boolean) { map[k] = v }
    fun putStringArrayList(k: String, v: java.util.ArrayList<String>?) { map[k] = v }
    fun getStringArrayList(k: String): java.util.ArrayList<String>? = map[k] as? java.util.ArrayList<String>
    fun containsKey(k: String): Boolean = map.containsKey(k)
    fun isEmpty(): Boolean = map.isEmpty()
}

class PersistableBundle {
    private val map = HashMap<String, Any?>()
    fun putBoolean(k: String, v: Boolean) { map[k] = v }
    fun getBoolean(k: String, def: Boolean): Boolean = map[k] as? Boolean ?: def
    fun isEmpty(): Boolean = map.isEmpty()
}

class IBinder

/** StatFs Android → java.io.File.getUsableSpace. */
class StatFs(path: String) {
    private val f = java.io.File(path)
    val availableBytes: Long get() = f.usableSpace
    val totalBytes: Long get() = f.totalSpace
}

/** StrictMode → no-op desktop (pas de logcat). */
object StrictMode {
    class ThreadPolicy private constructor() {
        class Builder {
            fun detectAll(): Builder = this
            fun penaltyLog(): Builder = this
            fun build(): ThreadPolicy = ThreadPolicy()
        }
        companion object { @JvmStatic fun detectAll(): Builder = Builder() }
    }
    class VmPolicy private constructor() {
        class Builder {
            fun detectLeakedClosableObjects(): Builder = this
            fun detectLeakedSqlLiteObjects(): Builder = this
            fun penaltyLog(): Builder = this
            fun build(): VmPolicy = VmPolicy()
        }
    }
    @JvmStatic fun setThreadPolicy(p: ThreadPolicy) {}
    @JvmStatic fun setVmPolicy(p: VmPolicy) {}
}
