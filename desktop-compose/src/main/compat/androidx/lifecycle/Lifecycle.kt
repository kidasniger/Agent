package androidx.lifecycle

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * collectAsStateWithLifecycle → collectAsState (desktop : la fenêtre vit
 * tant que l'app tourne ; la sémantique « ne collecter que si visible »
 * est couverte par la fenêtre Compose elle-même).
 */
@Composable
fun <T> StateFlow<T>.collectAsStateWithLifecycle(): State<T> = collectAsState()

@Composable
fun <T> Flow<T>.collectAsStateWithLifecycle(
    initial: T
): State<T> = stateIn(
    CoroutineScope(Dispatchers.Main + SupervisorJob()), SharingStarted.Eagerly, initial
).collectAsState()

/** ViewModel Android → classe de base portable. */
open class ViewModel {
    val viewModelScope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    protected open fun onCleared() {}
    fun clear() { onCleared(); viewModelScope.cancel() }
}

/** AndroidViewModel → ViewModel avec Application. */
open class AndroidViewModel(val application: android.content.Application) : ViewModel() {
    @JvmName("getApplicationTyped")
    fun <T : android.content.Application> getApplication(): T {
        @Suppress("UNCHECKED_CAST")
        return com.zagent.app.ZAgentApplication as T
    }
}

/** Lifecycle/lifecycleEventObserver → no-op desktop. */
class Lifecycle {
    enum class Event { ON_CREATE, ON_START, ON_RESUME, ON_PAUSE, ON_STOP, ON_DESTROY }
    val currentState: State get() = State.RESUMED
    enum class State { INITIALIZED, CREATED, STARTED, RESUMED, DESTROYED }

    private val observers = java.util.concurrent.CopyOnWriteArrayList<Any>()
    fun addObserver(observer: Any) { observers.add(observer) }
    fun removeObserver(observer: Any) { observers.remove(observer) }
}

fun interface LifecycleEventObserver {
    fun onStateChanged(source: Lifecycle, event: Lifecycle.Event)
}

