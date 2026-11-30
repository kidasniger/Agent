// COUCHE DE COMPATIBILITÉ ANDROID → JVM (Compose Desktop)
// ─────────────────────────────────────────────────────────────────────────────
// Objectif : compiler le code Kotlin de l'app Android ZAgent (dépôt CodeAgent)
// SANS le modifier, en fournissant des équivalents JVM des API android.* qu'il
// consomme. Chaque shim est fidèle à la sémantique Android documentée dans le
// code d'origine (voir les commentaires de référence aux lignes du code source).
// ─────────────────────────────────────────────────────────────────────────────

package android.content

import android.net.Uri
import java.io.File

/** Mode privé des préférences (valeur symbolique). */
const val MODE_PRIVATE: Int = 0

/**
 * SharedPreferences Android → fichier JSON sur disque.
 * Les préférences de l'app : "zagent_secure_prefs" (chiffrées sur Android),
 * "zagent_update", "terminal_prefs" (en clair). Sur desktop on persiste tout
 * dans ~/.zagent/prefs/<name>.json — sémantique get/put/contains/remove identique.
 */
interface SharedPreferences {
    fun getAll(): Map<String, Any?>
    fun getString(key: String, defValue: String?): String?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun getStringSet(key: String, defValue: Set<String>?): Set<String>?
    fun contains(key: String): Boolean
    fun edit(): SharedPreferences.Editor

    interface Editor {
        fun putString(key: String, value: String?): SharedPreferences.Editor
        fun putInt(key: String, value: Int): SharedPreferences.Editor
        fun putLong(key: String, value: Long): SharedPreferences.Editor
        fun putFloat(key: String, value: Float): SharedPreferences.Editor
        fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor
        fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor
        fun remove(key: String): SharedPreferences.Editor
        fun clear(): SharedPreferences.Editor
        fun commit(): Boolean
        fun apply()
    }
}

private sealed interface Op
private class PutOp(val key: String, val value: Any?) : Op
private class RemoveOp(val key: String) : Op
private object ClearOp : Op

/** Implémentation fichier JSON des SharedPreferences (thread-safe). */
class JsonSharedPreferences private constructor(private val file: File) : SharedPreferences {
    companion object {
        private val lock = Any()
        private val cache = java.util.concurrent.ConcurrentHashMap<String, JsonSharedPreferences>()

        fun obtain(dir: File, name: String): JsonSharedPreferences =
            cache.computeIfAbsent("$dir/$name") { JsonSharedPreferences(File(dir, "$name.json")) }
    }

    private val props = java.util.concurrent.ConcurrentHashMap<String, Any?>()
    @Volatile private var loaded = false

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            if (file.exists()) {
                runCatching {
                    val text = file.readText()
                    if (text.isNotBlank()) {
                        val obj = org.json.JSONObject(text)
                        for (k in obj.keys()) props[k] = obj.get(k)
                    }
                }
            }
            loaded = true
        }
    }

    private fun persistLocked() {
        file.parentFile?.mkdirs()
        runCatching {
            val obj = org.json.JSONObject()
            for ((k, v) in props) obj.put(k, v ?: org.json.JSONObject.NULL)
            file.writeText(obj.toString())
        }
    }

    override fun getAll(): Map<String, Any?> { ensureLoaded(); return props.toMap() }
    override fun getString(key: String, defValue: String?): String? {
        ensureLoaded(); val v = props[key]; return if (v is String) v else defValue
    }
    override fun getInt(key: String, defValue: Int): Int {
        ensureLoaded(); val v = props[key]
        return when (v) {
            is Int -> v; is Long -> v.toInt(); is Double -> v.toInt()
            is String -> v.toIntOrNull() ?: defValue; else -> defValue
        }
    }
    override fun getLong(key: String, defValue: Long): Long {
        ensureLoaded(); val v = props[key]
        return when (v) {
            is Long -> v; is Int -> v.toLong(); is Double -> v.toLong()
            is String -> v.toLongOrNull() ?: defValue; else -> defValue
        }
    }
    override fun getFloat(key: String, defValue: Float): Float {
        ensureLoaded(); val v = props[key]
        return when (v) {
            is Float -> v; is Double -> v.toFloat(); is Int -> v.toFloat()
            is String -> v.toFloatOrNull() ?: defValue; else -> defValue
        }
    }
    override fun getBoolean(key: String, defValue: Boolean): Boolean {
        ensureLoaded(); val v = props[key]
        return when (v) {
            is Boolean -> v; is String -> v.toBooleanStrictOrNull() ?: defValue; else -> defValue
        }
    }
    override fun getStringSet(key: String, defValue: Set<String>?): Set<String>? {
        ensureLoaded(); val v = props[key]
        return when (v) {
            is String -> runCatching {
                val arr = org.json.JSONArray(v)
                (0 until arr.length()).map { arr.optString(it) }.toSet()
            }.getOrNull() ?: defValue
            else -> defValue
        }
    }
    override fun contains(key: String): Boolean { ensureLoaded(); return props.containsKey(key) }
    override fun edit(): SharedPreferences.Editor = EditorImpl()

    private inner class EditorImpl : SharedPreferences.Editor {
        private val ops = java.util.concurrent.ConcurrentLinkedQueue<Op>()

        override fun putString(key: String, value: String?) = apply { ops.add(PutOp(key, value)) }
        override fun putInt(key: String, value: Int) = apply { ops.add(PutOp(key, value)) }
        override fun putLong(key: String, value: Long) = apply { ops.add(PutOp(key, value)) }
        override fun putFloat(key: String, value: Float) = apply { ops.add(PutOp(key, value)) }
        override fun putBoolean(key: String, value: Boolean) = apply { ops.add(PutOp(key, value)) }
        override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor {
            if (values == null) ops.add(RemoveOp(key))
            else ops.add(PutOp(key, org.json.JSONArray(values).toString()))
            return this
        }
        override fun remove(key: String) = apply { ops.add(RemoveOp(key)) }
        override fun clear() = apply { ops.add(ClearOp) }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            synchronized(lock) {
                ensureLoaded()
                for (op in ops) when (op) {
                    is PutOp -> props[op.key] = op.value
                    is RemoveOp -> props.remove(op.key)
                    ClearOp -> props.clear()
                }
                persistLocked()
            }
        }
    }
}

/**
 * Context Android → racine applicative desktop.
 * filesDir → ~/.zagent/files, cacheDir → ~/.zagent/cache (sous-projets
 * conversations/usage/activity/trash/updates, comme sur Android).
 */
open class Context {
    val filesDir: File = File(home(), ".zagent/files").apply { mkdirs() }
    val cacheDir: File = File(home(), ".zagent/cache").apply { mkdirs() }
    val externalCacheDir: File? = cacheDir

    val packageName: String = "com.zagent"
    val applicationInfo: android.content.pm.ApplicationInfo = android.content.pm.ApplicationInfo()

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        JsonSharedPreferences.obtain(File(home(), ".zagent/prefs"), name)

    open fun deleteSharedPreferences(name: String): Boolean {
        val f = File(File(home(), ".zagent/prefs"), "$name.json")
        return if (f.exists()) f.delete() else false
    }

    val contentResolver: ContentResolver = ContentResolver(this)

    open fun startActivity(intent: Intent) { /* desktop : liens gérés par LocalUriHandler */ }
    open fun startForegroundService(intent: Intent) { /* no-op desktop */ }
    open fun stopService(intent: Intent) { /* no-op desktop */ }

    open fun getSystemService(name: String): Any? = when (name) {
        CLIPBOARD_SERVICE -> clipboardManagerInstance
        VIBRATOR_SERVICE -> android.os.Vibrator()
        VIBRATOR_MANAGER_SERVICE -> android.os.VibratorManager()
        else -> null
    }

    val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager()

    fun getString(res: Int): String = com.zagent.app.StringsTable.resolve(res)
    fun getString(res: Int, vararg args: Any?): String {
        val base = com.zagent.app.StringsTable.resolve(res)
        return if (args.isEmpty()) base else java.text.MessageFormat.format(base, *args)
    }

    val assets: android.content.res.AssetManager = android.content.res.AssetManager()

    open val applicationContext: Context get() = this

    fun registerDefaultNetworkCallback(cb: android.net.ConnectivityManager.NetworkCallback) { /* desktop : toujours en ligne */ }
    fun unregisterNetworkCallback(cb: android.net.ConnectivityManager.NetworkCallback) {}

    companion object {
        const val MODE_PRIVATE: Int = 0
        private fun home(): String = System.getProperty("user.home") ?: "."

        @Volatile private var clipboardManagerInstance: ClipboardManager = ClipboardManager()

        const val CLIPBOARD_SERVICE = "clipboard"
        const val NOTIFICATION_SERVICE = "notification"
        const val POWER_SERVICE = "power"
        const val INPUT_METHOD_SERVICE = "input_method"
        const val ACTIVITY_SERVICE = "activity"
        const val CONNECTIVITY_SERVICE = "connectivity"
        const val VIBRATOR_SERVICE = "vibrator"
        const val VIBRATOR_MANAGER_SERVICE = "vibrator_manager"
    }
}

open class ContextWrapper : Context() {
    open val baseContext: Context get() = this
}

/** Contexte partagé du host desktop (Application). */
val DesktopContext: Context get() = com.zagent.app.ZAgentApplication

/** Classe de base des écrans "Activity" — sur desktop, la fenêtre Compose tient ce rôle. */
open class Activity : ContextWrapper() {
    val window: Any? = null
    val lifecycle: androidx.lifecycle.Lifecycle get() = androidx.lifecycle.Lifecycle()
    fun finish() { /* la fermeture de fenêtre est gérée par le host desktop */ }
    var requestedOrientation: Int
        get() = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        set(value) { /* no-op desktop */ }
}

/** Application Android → singleton desktop. */
open class Application : Context() {
    val baseContext: Context get() = this
}

/** ContentResolver → accès fichiers locaux (file:// et chemins bruts). */
open class ContentResolver(private val ctx: Context) {
    fun openAssetFileDescriptor(uri: Uri, mode: String): android.content.res.AssetFileDescriptor? =
        uriAsFile(uri)?.let { android.content.res.AssetFileDescriptor(it.length(), it.inputStream()) }
    fun openInputStream(uri: Uri): java.io.InputStream? = uriAsFile(uri)?.inputStream()
    fun openOutputStream(uri: Uri, mode: String = "wt"): java.io.OutputStream? = uriAsFile(uri)?.outputStream()
    fun openOutputStream(uri: Uri): java.io.OutputStream? = uriAsFile(uri)?.outputStream()
    fun getType(uri: Uri): String? = null
    fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): android.database.Cursor? {
        // Desktop : une seule « ligne » avec le nom du fichier (SAF simulé).
        val name = uriAsFile(uri)?.name ?: return null
        return DesktopCursor(name)
    }

    private fun uriAsFile(uri: Uri): File? = when {
        uri.toString().startsWith("file:") -> runCatching { File(java.net.URI(uri.toString())) }.getOrNull()
        uri.toString().startsWith("/") -> File(uri.toString())
        else -> null
    }
}

/** Intent Android — transport opaque d'action + data + extras. */
class Intent() {
    var action: String? = null
    var data: Uri? = null
    var dataString: String? = null
    var type: String? = null
    private val extras = java.util.concurrent.ConcurrentHashMap<String, Any?>()
    var flags: Int = 0
    var clipData: ClipData? = null

    constructor(action: String?) : this() { this.action = action }
    constructor(action: String?, uri: Uri) : this(action) { data = uri; dataString = uri.toString() }
    constructor(context: Context, cls: Class<*>) : this() { setPackage(context.packageName) }

    fun putExtra(name: String, value: Any?): Intent { extras[name] = value; return this }
    fun getStringExtra(name: String): String? = extras[name] as? String
    fun hasExtra(name: String): Boolean = extras.containsKey(name)
    fun setDataAndType(data: Uri, type: String): Intent { this.data = data; dataString = data.toString(); this.type = type; return this }
    fun addFlags(flags: Int): Intent { this.flags = this.flags or flags; return this }
    fun setPackage(pkg: String): Intent = this


    companion object {
        @JvmStatic fun createChooser(target: Intent, title: CharSequence?): Intent = target
        const val ACTION_VIEW = "android.intent.action.VIEW"
        const val ACTION_SEND = "android.intent.action.SEND"
        const val ACTION_SENDTO = "android.intent.action.SENDTO"
        const val ACTION_MAIN = "android.intent.action.MAIN"
        const val ACTION_GET_CONTENT = "android.intent.action.GET_CONTENT"
        const val ACTION_OPEN_DOCUMENT_TREE = "android.intent.action.OPEN_DOCUMENT_TREE"
        const val FLAG_ACTIVITY_NEW_TASK = 0x10000000
        const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000
        const val FLAG_ACTIVITY_CLEAR_TOP = 0x04000000
        const val FLAG_GRANT_READ_URI_PERMISSION = 0x00000001
        const val ACTION_APPLICATION_DETAILS_SETTINGS = "android.settings.APPLICATION_DETAILS_SETTINGS"
        const val EXTRA_TEXT = "android.intent.extra.TEXT"
        const val EXTRA_STREAM = "android.intent.extra.STREAM"
        const val EXTRA_SUBJECT = "android.intent.extra.SUBJECT"
        const val EXTRA_TITLE = "android.intent.extra.TITLE"
        const val EXTRA_EMAIL = "android.intent.extra.EMAIL"
    }

}

class ActivityNotFoundException : RuntimeException("Aucune activité ne peut gérer cette action")

/** Cursor d'une ligne (displayName d'un fichier local). */
internal class DesktopCursor(private val name: String) : android.database.Cursor {
    private var moved = false
    override fun moveToNext(): Boolean { val r = !moved; moved = true; return r }
    override fun moveToFirst(): Boolean { moved = true; return true }
    override fun getString(index: Int): String? = name
    override fun getColumnIndex(columnName: String): Int = if (columnName.endsWith("_display_name")) 0 else -1
    override fun close() {}
}

interface ComponentCallbacks2 {
    companion object { const val TRIM_MEMORY_RUNNING_LOW = 10 }
}
