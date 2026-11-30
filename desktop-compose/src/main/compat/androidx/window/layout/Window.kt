package androidx.window.layout

/**
 * WindowInfoTracker/FoldingFeature Android → desktop : pas de pliable.
 * windowLayoutInfo émet une liste vide (posture « table à dessin » jamais détectée).
 */
class WindowInfoTracker private constructor() {
    fun windowLayoutInfo(context: android.content.Context): kotlinx.coroutines.flow.Flow<WindowLayoutInfo> =
        kotlinx.coroutines.flow.flowOf(WindowLayoutInfo(emptyList()))

    companion object {
        @JvmStatic fun getOrCreate(context: android.content.Context): WindowInfoTracker = WindowInfoTracker()
    }
}

class WindowLayoutInfo(val displayFeatures: List<Any>)

class FoldingFeature {
    val state: State = State.FLAT
    enum class State { FLAT, HALF_OPENED }
}
