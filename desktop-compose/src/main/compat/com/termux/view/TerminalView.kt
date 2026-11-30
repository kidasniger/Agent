package com.termux.view

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.termux.terminal.TerminalSession
import com.termux.terminal.TextStyle as TStyle

/**
 * TerminalView Termux (Android) → rendu Canvas Compose desktop.
 * L'API consommée par l'app est conservée : attachSession, setTextSize,
 * setTypeface, setBackgroundColor, onScreenUpdated, currentSession, tag.
 * Le rendu et la saisie clavier sont réels (PTY branché).
 */
class TerminalView(
    ctx: android.content.Context,
    attrs: Any? = null
) : android.view.View(ctx) {

    var currentSession: TerminalSession? = null
        private set

    var textPxSize: Float = 16f
    var typefaceValue: java.awt.Font? = null

    internal var bg: Int = 0xFF0B0F17.toInt()

    /** Version d'écran : incrémentée par onScreenUpdated (force le redraw). */
    val revision = mutableLongStateOf(0L)

    fun attachSession(session: TerminalSession) { currentSession = session }

    var terminalViewClient: com.termux.view.TerminalViewClient? = null
        private set
    fun setTerminalViewClient(client: com.termux.view.TerminalViewClient) { terminalViewClient = client }

    var isFocusable: Boolean = true
    var isFocusableInTouchMode: Boolean = true

    override fun setTextSize(px: Float) { textPxSize = px }
    fun setTextSize(px: Int) { textPxSize = px.toFloat() }

    fun setTypeface(tf: android.graphics.Typeface?) {
        typefaceValue = tf?.font?.deriveFont(textPxSize)
            ?: java.awt.Font("Monospaced", java.awt.Font.PLAIN, textPxSize.toInt())
    }

    override fun setBackgroundColor(color: Int) { bg = color }

    override fun onScreenUpdated() { revision.value = revision.value + 1 }

    override fun requestFocus(): Boolean { return true }

    val appContext: android.content.Context get() = ctx ?: android.content.Context()

    /** Le tag Android (taille de police suivie par update {}). */
    var tag: Any? = null
}

/** Rendu + saisie réelle du terminal (Compose pur : TextMeasurer + drawRect). */
@Composable
fun TerminalCanvas(view: TerminalView?, modifier: Modifier = Modifier) {
    if (view == null) return
    val session = view.currentSession
    val emu = session?.emulator
    val measurer = rememberTextMeasurer()
    val fontSizeSp = (view.textPxSize * 0.75f).coerceAtLeast(9f) // px → sp approx.
    val monoStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSizeSp.sp)

    androidx.compose.foundation.Canvas(
        modifier = modifier
            .fillMaxSize()
            .focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type == KeyEventType.KeyDown && emu != null) {
                    val s = when {
                        ev.key == Key.Enter -> "\r"
                        ev.key == Key.Backspace -> "\u007F"
                        ev.key == Key.Tab -> "\t"
                        ev.key == Key.DirectionUp -> "\u001B[A"
                        ev.key == Key.DirectionDown -> "\u001B[B"
                        ev.key == Key.DirectionRight -> "\u001B[C"
                        ev.key == Key.DirectionLeft -> "\u001B[D"
                        else -> null
                    }
                    if (s != null) { session?.write(s); true } else false
                } else false
            }
    ) {
        if (emu == null) return@Canvas
        val widthPx = size.width
        val heightPx = size.height
        val sample = measurer.measure("M", monoStyle)
        val cellW = sample.size.width.toFloat().coerceAtLeast(1f)
        val cellH = sample.size.height.toFloat().coerceAtLeast(1f)

        drawRect(color = Color(view.bg))

        val cols = (widthPx / cellW).toInt().coerceAtLeast(4)
        val rows = (heightPx / cellH).toInt().coerceAtLeast(2)
        if (cols != emu.columns || rows != emu.rows) session?.resizePty(cols, rows)

        val colors = emu.mColors.mCurrentColors
        val visibleRows = minOf(emu.rows, rows)
        for (r in 0 until visibleRows) {
            val line = String(emu.screen.lineAt(r)).trimEnd('\u0000')
            val styles = emu.screen.styleAt(r)
            var runStart = 0
            var runStyle = if (styles.isNotEmpty()) styles[0] else TStyle.DEFAULT
            var c = 0
            while (c < emu.columns && c < line.length) {
                if (styles[c] != runStyle) {
                    drawRun(measurer, line, runStart, c, runStyle, colors, r, cellW, cellH, monoStyle)
                    runStart = c
                    runStyle = styles[c]
                }
                c++
            }
            if (runStart < line.length && runStart < emu.columns) {
                drawRun(measurer, line, runStart, line.length, runStyle, colors, r, cellW, cellH, monoStyle)
            }
        }
        // Curseur : trait vertical fin, couleur curseur.
        if (emu.cursorVisible) {
            val cursorColor = Color(colors[TStyle.COLOR_INDEX_CURSOR] or 0xFF000000.toInt())
            drawRect(
                color = cursorColor,
                topLeft = Offset(emu.cursorCol * cellW, emu.cursorRow * cellH),
                size = androidx.compose.ui.geometry.Size(cellW * 0.12f, cellH)
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawRun(
    measurer: androidx.compose.ui.text.TextMeasurer,
    line: String,
    start: Int,
    end: Int,
    style: Long,
    colors: IntArray,
    row: Int,
    cellW: Float,
    cellH: Float,
    base: TextStyle
) {
    val fgIdx = TStyle.foreColor(style)
    val bgIdx = TStyle.backColor(style)
    var fg = when {
        fgIdx in 0..255 -> colors[fgIdx] or 0xFF000000.toInt()
        else -> colors[TStyle.COLOR_INDEX_FOREGROUND] or 0xFF000000.toInt()
    }
    var bg = when {
        bgIdx in 0..255 -> colors[bgIdx] or 0xFF000000.toInt()
        else -> colors[TStyle.COLOR_INDEX_BACKGROUND] or 0xFF000000.toInt()
    }
    val attrs = TStyle.attributes(style)
    if (attrs and TStyle.INVERSE != 0) { val t = fg; fg = bg; bg = t }

    val text = line.substring(start.coerceIn(0, line.length), end.coerceAtMost(line.length))
    if (text.isEmpty()) return
    if (bg != (colors[TStyle.COLOR_INDEX_BACKGROUND] or 0xFF000000.toInt())) {
        drawRect(
            color = Color(bg),
            topLeft = Offset(start * cellW, row * cellH),
            size = androidx.compose.ui.geometry.Size(cellW * (end - start), cellH)
        )
    }
    val styled = base.copy(
        color = Color(fg),
        fontWeight = if (attrs and TStyle.BOLD != 0) androidx.compose.ui.text.font.FontWeight.Bold
        else androidx.compose.ui.text.font.FontWeight.Normal
    )
    val laid = measurer.measure(text, styled)
    drawText(laid, topLeft = Offset(start * cellW, row * cellH))
}
