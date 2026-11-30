package com.termux.view

/**
 * TerminalViewClient Termux — callbacks clavier/gestes consommés par
 * TerminalController.terminalViewClient().
 */
interface TerminalViewClient {
    fun onScale(scale: Float): Float
    fun onSingleTapUp(e: android.view.MotionEvent?): Boolean
    fun shouldBackButtonBeMappedToEscape(): Boolean
    fun shouldEnforceCharBasedInput(): Boolean
    fun shouldUseCtrlSpaceWorkaround(): Boolean
    fun isTerminalViewSelected(): Boolean
    fun copyModeChanged(copyMode: Boolean)
    fun onKeyDown(keyCode: Int, e: android.view.KeyEvent?, session: com.termux.terminal.TerminalSession?): Boolean
    fun onKeyUp(keyCode: Int, e: android.view.KeyEvent?): Boolean
    fun onLongPress(event: android.view.MotionEvent?): Boolean
    fun readControlKey(): Boolean
    fun readAltKey(): Boolean
    fun readShiftKey(): Boolean
    fun readFnKey(): Boolean
    fun onCodePoint(codePoint: Int, ctrlDown: Boolean, session: com.termux.terminal.TerminalSession?): Boolean
    fun onEmulatorSet()
}
