package androidx.activity.result.contract

import androidx.compose.runtime.Composable
import java.io.File
import javax.swing.JFileChooser
import javax.swing.JOptionPane

/**
 * Contrats ActivityResult Android → sélecteurs Swing sur desktop.
 * Chaque contrat ouvre un dialogue NATIF de sélection de fichier/dossier,
 * puis résout le résultat sous forme d'Uri "file:///..." (comme SAF Android).
 */
object ActivityResultContracts {

    interface Contract<I, O> {
        fun resolve(input: Any?): O
    }

    /** OpenDocumentTree → JFileChooser DIRECTORIES_ONLY. */
    class OpenDocumentTree : Contract<Unit, android.net.Uri?> {
        override fun resolve(input: Any?): android.net.Uri? {
            val fc = JFileChooser()
            fc.fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            fc.dialogTitle = "Choisir un dossier"
            return if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                android.net.Uri.parse("file://" + fc.selectedFile.absolutePath)
            } else null
        }
    }

    /** GetContent → JFileChooser generic (n'importe quel fichier). */
    class GetContent : Contract<String, android.net.Uri?> {
        override fun resolve(input: Any?): android.net.Uri? {
            val fc = JFileChooser()
            fc.dialogTitle = "Choisir un fichier"
            return if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                android.net.Uri.parse("file://" + fc.selectedFile.absolutePath)
            } else null
        }
    }

    /** OpenDocument → GetContent. */
    class OpenDocument : Contract<Array<String>, android.net.Uri?> {
        override fun resolve(input: Any?): android.net.Uri? {
            val fc = JFileChooser()
            fc.dialogTitle = "Choisir un fichier"
            return if (fc.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                android.net.Uri.parse("file://" + fc.selectedFile.absolutePath)
            } else null
        }
    }

    /** CreateDocument(mime) → dialogue d'enregistrement Swing. */
    class CreateDocument(private val mime: String) : Contract<String, android.net.Uri?> {
        override fun resolve(input: Any?): android.net.Uri? {
            val fc = JFileChooser()
            fc.dialogTitle = "Enregistrer"
            fc.selectedFile = File(input?.toString() ?: "export")
            return if (fc.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                val f = fc.selectedFile
                val name = f.name
                val ext = when {
                    mime == "application/json" && !name.endsWith(".json") -> ".json"
                    mime == "application/zip" && !name.endsWith(".zip") -> ".zip"
                    mime == "text/markdown" && !name.endsWith(".md") -> ".md"
                    mime == "application/pdf" && !name.endsWith(".pdf") -> ".pdf"
                    else -> ""
                }
                val final = if (ext.isNotEmpty()) File(f.parentFile, name + ext) else f
                android.net.Uri.parse("file://" + final.absolutePath)
            } else null
        }
    }

    /** RequestPermission → toujours accordée sur desktop. */
    class RequestPermission : Contract<String, Boolean> {
        override fun resolve(input: Any?): Boolean = true
    }
}
