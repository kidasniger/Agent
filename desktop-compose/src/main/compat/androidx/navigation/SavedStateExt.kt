package androidx.navigation

import androidx.savedstate.SavedState
import androidx.savedstate.read

/** SavedState.getString (variante desktop : lecture via read{}). */
fun SavedState.getString(key: String): String? =
    this.read { getStringOrNull(key) }
