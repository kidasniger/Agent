package android.content

/** Presse-papiers Android → java.awt.datatransfer. */
class ClipData private constructor(val items: List<Item>) {
    class Item(val text: CharSequence) {
        fun coerceToText(ctx: Context): CharSequence = text
    }

    fun getItemAt(i: Int): Item = items[i]
    val itemCount: Int get() = items.size
    val description: ClipDescription get() = ClipDescription(null, arrayOf("text/plain"))
    val extras: android.os.PersistableBundle get() = android.os.PersistableBundle()

    companion object {
        @JvmStatic fun newRawUri(label: CharSequence, uri: android.net.Uri): ClipData =
            ClipData(listOf(Item(uri.toString())))
        @JvmStatic fun newPlainText(label: CharSequence, text: CharSequence): ClipData =
            ClipData(listOf(Item(text)))
    }
}

class ClipDescription(val label: CharSequence?, val mimeTypes: Array<out String>) {
    var description: android.os.PersistableBundle = android.os.PersistableBundle()
    var extras: android.os.PersistableBundle = android.os.PersistableBundle()

    fun hasMimeType(mime: String): Boolean = mimeTypes.contains(mime)
    companion object { const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE" }
}

class ClipboardManager {
    var primaryClip: ClipData? = null
        private set

    fun setPrimaryClip(clip: ClipData) {
        primaryClip = clip
        runCatching {
            val board = java.awt.Toolkit.getDefaultToolkit().systemClipboard
            board.setContents(
                java.awt.datatransfer.StringSelection(clip.items.firstOrNull()?.text?.toString() ?: ""),
                null
            )
        }
    }
}
