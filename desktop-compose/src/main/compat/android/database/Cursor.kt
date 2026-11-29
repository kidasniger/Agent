package android.database

/** Cursor Android → ligne unique simulée sur desktop (requêtes SAF). */
interface Cursor : java.io.Closeable {
    fun moveToNext(): Boolean
    fun moveToFirst(): Boolean
    fun getString(index: Int): String?
    fun getColumnIndex(name: String): Int
    override fun close()
}

object OpenableColumns {
    const val DISPLAY_NAME: String = "_display_name"
}
