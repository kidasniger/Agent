package android.view.inputmethod

/** InputMethodManager → no-op desktop (clavier logiciel inexistant). */
class InputMethodManager {
    fun showSoftInput(v: android.view.View, flags: Int) {}
    fun hideSoftInputFromWindow(token: Any?, flags: Int) {}
}
