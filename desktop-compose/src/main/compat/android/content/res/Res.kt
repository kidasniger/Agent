package android.content.res

/** AssetManager Android → ressources du classpath (src/main/resources). */
class AssetManager {
    fun open(name: String): java.io.InputStream =
        Thread.currentThread().contextClassLoader?.getResourceAsStream(name)
            ?: java.io.File("src/main/resources/$name").takeIf { it.exists() }?.inputStream()
            ?: throw java.io.FileNotFoundException("Ressource absente : $name")
}

/** Configuration Android → dimensions de la fenêtre desktop. */
class Configuration {
    var orientation: Int = ORIENTATION_PORTRAIT
    var screenHeightDp: Int = 800
    var screenWidthDp: Int = 480
    var uiMode: Int = UI_MODE_NIGHT_UNDEFINED

    companion object {
        const val ORIENTATION_PORTRAIT = 1
        const val ORIENTATION_LANDSCAPE = 2
        const val UI_MODE_NIGHT_NO = 0x20
        const val UI_MODE_NIGHT_YES = 0x30
        const val UI_MODE_NIGHT_UNDEFINED = 0x0
    }
}


/** AssetFileDescriptor Android → fichier + flux sur desktop (Closeable pour use{}). */
class AssetFileDescriptor(val length: Long, private val stream: java.io.InputStream) : java.io.Closeable {
    override fun close() { runCatching { stream.close() } }
    fun createInputStream(): java.io.InputStream = stream
}
