package androidx.activity

/** ComponentActivity → fenêtre desktop (tout passe par Compose). */
open class ComponentActivity : android.content.Activity()

/** viewModels() → holder simple du ViewModel unique de l'app. */
class ViewModelLazy<VM : androidx.lifecycle.ViewModel>(private val create: () -> VM) : Lazy<VM> {
    private var cached: VM? = null
    override val value: VM
        get() { if (cached == null) cached = create(); return cached!! }
    override fun isInitialized(): Boolean = cached != null
}

@JvmName("viewModels")
@Suppress("UNCHECKED_CAST")
fun <VM : androidx.lifecycle.ViewModel> android.content.Activity.viewModels(): Lazy<VM> =
    ViewModelLazy {
        com.zagent.app.ZAgentDesktopViewModelHolder as VM
    }
