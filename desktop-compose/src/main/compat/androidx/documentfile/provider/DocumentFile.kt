package androidx.documentfile.provider

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * DocumentFile (SAF Android) → arbre de fichiers local sur desktop.
 * fromTreeUri reçoit une Uri "file:///chemin" (le sélecteur de dossier desktop
 * produit ce format) et le reste de l'API est implémenté sur java.io.File.
 */
open class DocumentFile {
    internal var file: File? = null


    open val isDirectory: Boolean get() = file?.isDirectory == true
    open val isFile: Boolean get() = file?.isFile == true
    open val uri: Uri get() = android.net.Uri.parse("file://" + (file?.absolutePath ?: ""))
    open val name: String? get() = file?.name

    fun exists(): Boolean = file?.exists() == true
    fun length(): Long = file?.length() ?: 0L
    fun lastModified(): Long = file?.lastModified() ?: 0L

    fun listFiles(): Array<DocumentFile> =
        file?.listFiles()?.map { f -> of(f) }?.toTypedArray() ?: emptyArray()

    fun createFile(mime: String, name: String): DocumentFile? {
        val f = File(file, name)
        runCatching { f.parentFile?.mkdirs(); f.createNewFile() }
        return if (f.exists()) of(f) else null
    }

    fun createDirectory(name: String): DocumentFile? {
        val f = File(file, name)
        return if (f.mkdirs() || f.isDirectory) of(f) else null
    }

    fun delete(): Boolean = file?.delete() ?: false
    fun renameTo(name: String): DocumentFile? {
        val dest = File(file?.parentFile, name)
        return if (file?.renameTo(dest) == true) of(dest) else null
    }

    fun findFile(name: String): DocumentFile? =
        file?.listFiles()?.firstOrNull { it.name == name }?.let { of(it) }

    fun canRead(): Boolean = file?.canRead() == true
    fun canWrite(): Boolean = file?.canWrite() == true

    companion object {
        @JvmStatic fun fromTreeUri(context: Context, uri: Uri): DocumentFile {
            val raw = uri.toString()
            val path = when {
                raw.startsWith("file:") -> java.net.URI(raw).path ?: raw.removePrefix("file:")
                raw.startsWith("/") -> raw
                else -> null
            } ?: return RootDocument
            return of(File(path))
        }

        @JvmStatic fun fromFile(f: File): DocumentFile = of(f)

        @JvmStatic fun fromSingleUri(context: Context, uri: Uri): DocumentFile =
            fromTreeUri(context, uri)

        private fun of(f: File): DocumentFile = object : DocumentFile() {
            init { this.file = f }
        }.also { it.file = f }

        /** Document racine nul (retour des erreurs). */
        private object RootDocument : DocumentFile()
    }
}

/** Flux d'un DocumentFile (utilisé par copyTree de MainViewModel). */
fun DocumentFile.inputStream(): InputStream? = file?.inputStream()
fun DocumentFile.outputStream(): OutputStream? = file?.outputStream()
