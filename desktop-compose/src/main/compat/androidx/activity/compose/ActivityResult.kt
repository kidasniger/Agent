package androidx.activity.compose

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Activity Result API Android → sélecteurs de fichiers desktop (JFileChooser).
 * Les contrats utilisés par l'app : OpenDocumentTree (dossier), GetContent
 * (fichier quelconque), CreateDocument (enregistrement), RequestPermission
 * (toujours accordée sur desktop).
 */

/** Le « launcher » retourné : launch(input) → callback onResult. */
class ManagedActivityResultLauncher<I, O>(
    private val contract: ActivityResultContracts.Contract<I, O>,
    private val onResult: (O) -> Unit
) {
    fun launch(input: I?) {
        @Suppress("UNCHECKED_CAST")
        val out = contract.resolve(input as? Any)
        onResult(out)
    }


    fun unregister() {}
    val isRegistered: Boolean get() = true
}

@Composable
fun <I, O> rememberLauncherForActivityResult(
    contract: ActivityResultContracts.Contract<I, O>,
    onResult: (O) -> Unit
): ManagedActivityResultLauncher<I, O> = remember(contract) {
    ManagedActivityResultLauncher(contract, onResult)
}

/** BackHandler Android → no-op desktop (retour géré par la fenêtre). */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    // Le retour arrière est géré par le NavHost Compose Multiplatform.
}

/** PredictiveBackHandler → no-op desktop. */
@Composable
fun PredictiveBackHandler(enabled: Boolean = true, onBack: suspend (progress: Flow<Float>) -> Unit) {
}

/** setContent Android → le host desktop compose déjà ; ici no-op. */
fun android.content.Activity.setContent(
    content: @Composable () -> Unit
) { /* Main.kt gère la composition */ }

/** enableEdgeToEdge → no-op desktop. */
fun android.content.Activity.enableEdgeToEdge() {}
