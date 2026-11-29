package com.termux.terminal

/**
 * Émulateur de terminal VT100/VT102 fidèle (fenêtre 80×N + historique) pour
 * le portage desktop de ZAgent. Reprise de la sémantique de l'évaluateur
 * Termux (terminal-emulator) : gestion des échappements CSI, SGR, modes,
 * sauvegarde/restauration du curseur, régions de défilement — réduite à ce
 * que le code de l'app consomme (transcript, paste, reset, couleurs, screen).
 *
 * Le rendu est fait par com.termux.view.TerminalView (Canvas Compose) et la
 * session par com.termux.terminal.TerminalSession (PTY pty4j).
 */
class TerminalEmulator(
    private val session: TerminalSession?,
    private val transcriptRows: Int
) {
    /** Lignes de l'écran courant + historique défilé. */
    val screen = TerminalBuffer(80, 24, transcriptRows)

    val mColors = TerminalColors()

    /** Curseur. */
    var cursorRow: Int = 0
        private set
    var cursorCol: Int = 0
        private set
    var cursorBlink: Boolean = false
        private set
    var cursorVisible: Boolean = true
        private set

    private var savedRow = 0
    private var savedCol = 0
    private var topMargin = 0
    private var bottomMargin = 23
    private var currentStyle: Long = TextStyle.DEFAULT
    private var last: Int = ' '.code

    /** Titre dynamique (séquence OSC 0/2). */
    var title: String = ""
        private set


    fun reset() {
        screen.reset()
        cursorRow = 0
        cursorCol = 0
        topMargin = 0
        bottomMargin = rows - 1
        currentStyle = TextStyle.DEFAULT
        title = ""
    }

    val rows: Int get() = screen.rows
    val columns: Int get() = screen.columns

    fun resize(cols: Int, rowsN: Int) {
        screen.resize(cols, rowsN)
        topMargin = 0
        bottomMargin = rowsN - 1
    }

    /** Coller : les caractères sont tapés comme au clavier. */
    fun paste(text: String) {
        for (ch in text) {
            when (ch) {
                '\n' -> session?.write("\r".toByteArray())
                '\r' -> session?.write("\r".toByteArray())
                '\t' -> session?.write("\t".toByteArray())
                else -> session?.write(ch.toString().toByteArray())
            }
        }
    }

    /** Le texte affiché (écran + historique) — utilisé par transcriptText. */
    fun getTranscriptText(): String = screen.transcriptText

    fun getSelectedText(x0: Int, y0: Int, x1: Int, y1: Int): String = screen.selectedText(x0, y0, x1, y1)

    /** Point d'entrée des octets PTY → écran. */
    fun append(byte: Int) {
        processByte(byte.toByte())
        session?.client?.onTextChanged(session)
    }

    fun append(bytes: ByteArray, count: Int) {
        for (i in 0 until count) processByte(bytes[i])
        session?.client?.onTextChanged(session)
    }

    // ── Machine d'état des échappements ──────────────────────────────────────
    private var escState = 0 // 0 normal ; 1 après ESC ; 2 CSI ; 3 OSC ; 4 paramètres OSC

    private fun processByte(b: Byte) {
        when (escState) {
            0 -> when (val c = b.toInt() and 0xFF) {
                0x1B -> escState = 1
                '\r'.code -> cursorCol = 0
                '\n'.code -> lineFeed()
                0x0B, 0x0C -> lineFeed()
                '\t'.code -> {
                    // tabulation tous les 8
                    cursorCol = ((cursorCol / 8) + 1) * 8
                    if (cursorCol >= columns) cursorCol = columns - 1
                }
                0x08 -> if (cursorCol > 0) cursorCol-- // backspace
                0x07 -> session?.client?.onBell(session)
                in 0x20..0x7E -> putChar(c.toChar())
                in 0xA0..0xFF -> putChar(c.toChar())
                else -> { /* contrôles ignorés */ }
            }
            1 -> when (b.toInt() and 0xFF) {
                '['.code -> { escState = 2; csiParams.clear(); csiPrivate = false }
                ']'.code -> { escState = 3; oscBuffer.setLength(0) }
                '('.code -> escState = 5
                ')'.code -> escState = 5
                '7'.code -> { savedRow = cursorRow; savedCol = cursorCol } // DECSC
                '8'.code -> { cursorRow = savedRow; cursorCol = savedCol } // DECRC
                'D'.code -> lineFeed()
                'M'.code -> if (cursorRow > topMargin) cursorRow--
                'E'.code -> { cursorCol = 0; lineFeed() }
                'c'.code -> reset() // RIS
                else -> escState = 0
            }
            2 -> { // CSI
                val c = b.toInt() and 0xFF
                when {
                    c == '?'.code -> csiPrivate = true
                    c in '0'.code..'9'.code -> csiParams.addLast(c - '0'.code)
                    c == ';'.code -> csiParams.add(0) // séparateur
                    c >= 0x40 && c <= 0x7E -> { processCsi(c.toChar()); escState = 0 }
                    c == 'm'.code -> { processCsi('m'); escState = 0 }
                    else -> { /* ignorer */ }
                }
            }
            3 -> { // OSC — titre jusqu'à BEL ou ESC \
                val c = b.toInt() and 0xFF
                if (c == 0x07) { finishOsc(); escState = 0 }
                else if (c == 0x1B) { escState = 4 }
                else oscBuffer.append(c.toChar())
            }
            4 -> {
                if (b.toInt() == '\\'.code) { finishOsc(); escState = 0 } else escState = 0
            }
            5 -> escState = 0 // octet de charset ignoré
        }
        last = b.toInt()
    }

    private val csiParams = java.util.ArrayDeque<Int>()
    private var csiPrivate = false
    private val oscBuffer = StringBuilder()

    private fun csiParam(i: Int, def: Int): Int = if (i < csiParams.size) csiParams.elementAt(i) else def
    private fun csiParamCount(): Int = csiParams.size

    private fun finishOsc() {
        val text = oscBuffer.toString()
        val i = text.indexOf(';')
        if (i == 1 || i == 2) title = text.substring(i + 1)
    }

    private fun processCsi(final: Char) {
        val p0 = csiParam(0, -1)
        when (final) {
            'A' -> cursorRow = (cursorRow - (if (p0 < 1) 1 else p0)).coerceAtLeast(topMargin)
            'B' -> cursorRow = (cursorRow + (if (p0 < 1) 1 else p0)).coerceAtMost(bottomMargin)
            'C' -> cursorCol = (cursorCol + (if (p0 < 1) 1 else p0)).coerceAtMost(columns - 1)
            'D' -> cursorCol = (cursorCol - (if (p0 < 1) 1 else p0)).coerceAtLeast(0)
            'E' -> { cursorRow = (cursorRow + (if (p0 < 1) 1 else p0)).coerceAtMost(bottomMargin); cursorCol = 0 }
            'F' -> { cursorRow = (cursorRow - (if (p0 < 1) 1 else p0)).coerceAtLeast(topMargin); cursorCol = 0 }
            'G', '`' -> cursorCol = (if (p0 < 1) 1 else p0) - 1
            'd' -> cursorRow = (if (p0 < 1) 1 else p0) - 1
            'H', 'f' -> {
                val r = csiParam(0, 1)
                val c = csiParam(1, 1)
                cursorRow = (r - 1).coerceIn(topMargin, bottomMargin)
                cursorCol = (c - 1).coerceIn(0, columns - 1)
            }
            'J' -> when (p0) {
                -1, 0 -> { // du curseur à la fin
                    screen.clearRegion(cursorCol, cursorRow, columns - 1, cursorRow)
                    if (cursorRow < rows - 1) screen.clearRegion(0, cursorRow + 1, columns - 1, rows - 1)
                }
                1 -> {
                    screen.clearRegion(0, 0, columns - 1, cursorRow - 1)
                    screen.clearRegion(0, cursorRow, cursorCol, cursorRow)
                }
                2 -> screen.clearRegion(0, 0, columns - 1, rows - 1)
                3 -> screen.clearHistory()
            }
            'K' -> when (p0) {
                -1, 0 -> screen.clearRegion(cursorCol, cursorRow, columns - 1, cursorRow)
                1 -> screen.clearRegion(0, cursorRow, cursorCol, cursorRow)
                2 -> screen.clearRegion(0, cursorRow, columns - 1, cursorRow)
            }
            'L' -> { // insert lines
                val n = if (p0 < 1) 1 else p0
                screen.insertLines(cursorRow, n, bottomMargin)
            }
            'M' -> { // delete lines
                val n = if (p0 < 1) 1 else p0
                screen.deleteLines(cursorRow, n, bottomMargin)
            }
            'P' -> screen.deleteChars(cursorRow, cursorCol, if (p0 < 1) 1 else p0)
            '@' -> screen.insertChars(cursorRow, cursorCol, if (p0 < 1) 1 else p0)
            'X' -> screen.clearRegion(cursorCol, cursorRow, cursorCol + (if (p0 < 1) 1 else p0) - 1, cursorRow)
            'S' -> screen.scrollUp(if (p0 < 1) 1 else p0)
            'T' -> screen.scrollDown(if (p0 < 1) 1 else p0)
            'm' -> processSgr()
            'r' -> { // DECSTBM
                topMargin = (csiParam(0, 1) - 1).coerceAtLeast(0)
                bottomMargin = (csiParam(1, rows) - 1).coerceAtMost(rows - 1)
                cursorRow = topMargin
                cursorCol = 0
            }
            's' -> { savedRow = cursorRow; savedCol = cursorCol }
            'u' -> { cursorRow = savedRow; cursorCol = savedCol }
            'h', 'l' -> { // modes DEC private
                if (csiPrivate) {
                    when (p0) {
                        25 -> cursorVisible = final == 'h'
                        2004 -> { /* bracketed paste : ignoré */ }
                    }
                }
            }
            'n' -> when (p0) {
                5 -> session?.write(byteArrayOf(0x1B, '['.code.toByte(), '0'.code.toByte(), 'n'.code.toByte()))
                6 -> session?.write("\u001B[${cursorRow + 1};${cursorCol + 1}R".toByteArray())
            }
            'c' -> session?.write("\u001B[?6c".toByteArray()) // device attributes
            else -> { /* autres séquences ignorées */ }
        }
    }

    private val sgrFg: Int? get() = null

    private fun processSgr() {
        if (csiParams.isEmpty()) { currentStyle = TextStyle.DEFAULT; return }
        var i = 0
        while (i < csiParams.size) {
            when (val v = csiParams.elementAt(i)) {
                0 -> currentStyle = TextStyle.DEFAULT
                1 -> currentStyle = currentStyle or TextStyle.BOLD.toLong()
                2 -> currentStyle = currentStyle and TextStyle.DIM.toLong().inv()
                3 -> currentStyle = currentStyle or TextStyle.ITALIC.toLong()
                4 -> currentStyle = currentStyle or TextStyle.UNDERLINE.toLong()
                7 -> currentStyle = currentStyle or TextStyle.INVERSE.toLong()
                22 -> currentStyle = currentStyle and (TextStyle.BOLD or TextStyle.ITALIC).toLong().inv()
                23 -> currentStyle = currentStyle and TextStyle.ITALIC.toLong().inv()
                24 -> currentStyle = currentStyle and TextStyle.UNDERLINE.toLong().inv()
                27 -> currentStyle = currentStyle and TextStyle.INVERSE.toLong().inv()
                in 30..37 -> currentStyle = TextStyle.withFg(currentStyle, v - 30 + 1)
                39 -> currentStyle = TextStyle.withFg(currentStyle, TextStyle.COLOR_INDEX_FOREGROUND)
                in 40..47 -> currentStyle = TextStyle.withBg(currentStyle, v - 40 + 1)
                49 -> currentStyle = TextStyle.withBg(currentStyle, TextStyle.COLOR_INDEX_BACKGROUND)
                38 -> { // couleur étendue
                    val kind = csiParams.elementAtOrNull(i + 1)
                    when (kind) {
                        5 -> { val idx = csiParams.elementAtOrNull(i + 2) ?: 0; currentStyle = TextStyle.withFg(currentStyle, idx); i += 2 }
                        2 -> {
                            val r = csiParams.elementAtOrNull(i + 2) ?: 0
                            val g = csiParams.elementAtOrNull(i + 3) ?: 0
                            val b = csiParams.elementAtOrNull(i + 4) ?: 0
                            currentStyle = TextStyle.withFg(currentStyle, 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
                            i += 4
                        }
                    }
                }
                48 -> {
                    val kind = csiParams.elementAtOrNull(i + 1)
                    when (kind) {
                        5 -> { val idx = csiParams.elementAtOrNull(i + 2) ?: 0; currentStyle = TextStyle.withBg(currentStyle, idx); i += 2 }
                        2 -> {
                            val r = csiParams.elementAtOrNull(i + 2) ?: 0
                            val g = csiParams.elementAtOrNull(i + 3) ?: 0
                            val b = csiParams.elementAtOrNull(i + 4) ?: 0
                            currentStyle = TextStyle.withBg(currentStyle, 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b)
                            i += 4
                        }
                    }
                }
                in 90..97 -> currentStyle = TextStyle.withFg(currentStyle, v - 90 + 9)
                in 100..107 -> currentStyle = TextStyle.withBg(currentStyle, v - 100 + 9)
            }
            i++
        }
    }

    private fun putChar(c: Char) {
        if (cursorCol >= columns) {
            cursorCol = columns - 1
            lineFeed()
        }
        screen.setChar(cursorRow, cursorCol, c, currentStyle)
        cursorCol++
    }

    private fun lineFeed() {
        if (cursorRow == bottomMargin) screen.scrollUp(1)
        else if (cursorRow < rows - 1) cursorRow++
    }
}

/** Buffer de l'écran + historique défilé (transcript). */
class TerminalBuffer(var columns: Int, var rows: Int, private val historyRows: Int) {
    /** Style packé par cellule. */
    private var cells: Array<CharArray> = arrayOf()
    private var styles: Array<LongArray> = arrayOf()

    /** Historique (lignes défilées) : liste de (texte, styles). */
    private val history = java.util.ArrayDeque<Pair<String, LongArray>>()

    init { resize(columns, rows) }

    fun reset() {
        history.clear()
        for (r in 0 until rows) java.util.Arrays.fill(cells[r], ' ')
        for (r in 0 until rows) java.util.Arrays.fill(styles[r], TextStyle.DEFAULT)
    }

    fun resize(cols: Int, rowsN: Int) {
        val newCells = Array(rowsN) { CharArray(cols) { ' ' } }
        val newStyles = Array(rowsN) { LongArray(cols) { TextStyle.DEFAULT } }
        for (r in 0 until minOf(rows, rowsN)) {
            for (c in 0 until minOf(columns, cols)) {
                newCells[r][c] = cells.getOrNull(r)?.get(c) ?: ' '
                newStyles[r][c] = styles.getOrNull(r)?.get(c) ?: TextStyle.encode(0xFFFFFF, 0x000000)
            }
        }
        cells = newCells
        styles = newStyles
        columns = cols
        rows = rowsN
    }

    fun setChar(row: Int, col: Int, c: Char, style: Long) {
        if (row < 0 || row >= rows || col < 0 || col >= columns) return
        cells[row][col] = c
        styles[row][col] = style
    }

    fun clearRegion(c0: Int, r0: Int, c1: Int, r1: Int) {
        for (r in r0..r1) {
            if (r < 0 || r >= rows) continue
            for (c in c0..c1) {
                if (c < 0 || c >= columns) continue
                cells[r][c] = ' '
                styles[r][c] = TextStyle.encode(0xFFFFFF, 0x000000)
            }
        }
    }

    fun clearHistory() { history.clear() }

    fun scrollUp(n: Int) {
        repeat(n) {
            history.addLast(String(cells[0]) to styles[0].copyOf())
            if (history.size > historyRows) history.removeFirst()
            for (r in 0 until rows - 1) { cells[r] = cells[r + 1]; styles[r] = styles[r + 1] }
            cells[rows - 1] = CharArray(columns) { ' ' }
            styles[rows - 1] = LongArray(columns) { TextStyle.DEFAULT }
        }
    }

    fun scrollDown(n: Int) {
        repeat(n) {
            for (r in rows - 1 downTo 1) { cells[r] = cells[r - 1]; styles[r] = styles[r - 1] }
            cells[0] = CharArray(columns) { ' ' }
            styles[0] = LongArray(columns) { TextStyle.DEFAULT }
        }
    }

    fun insertLines(row: Int, n: Int, bottom: Int) {
        for (i in 0 until n) {
            for (r in bottom downTo row + 1) { cells[r] = cells[r - 1]; styles[r] = styles[r - 1] }
            cells[row] = CharArray(columns) { ' ' }
            styles[row] = LongArray(columns) { TextStyle.DEFAULT }
        }
    }

    fun deleteLines(row: Int, n: Int, bottom: Int) {
        for (i in 0 until n) {
            for (r in row until bottom) { cells[r] = cells[r + 1]; styles[r] = styles[r + 1] }
            cells[bottom] = CharArray(columns) { ' ' }
            styles[bottom] = LongArray(columns) { TextStyle.DEFAULT }
        }
    }

    fun deleteChars(row: Int, col: Int, n: Int) {
        if (row < 0 || row >= rows) return
        for (c in col until columns - n) {
            if (c + n < columns) { cells[row][c] = cells[row][c + n]; styles[row][c] = styles[row][c + n] }
        }
        for (c in maxOf(0, columns - n) until columns) {
            cells[row][c] = ' '
            styles[row][c] = TextStyle.encode(0xFFFFFF, 0x000000)
        }
    }

    fun insertChars(row: Int, col: Int, n: Int) {
        if (row < 0 || row >= rows) return
        for (c in columns - 1 downTo col + n) {
            if (c - n >= 0) { cells[row][c] = cells[row][c - n]; styles[row][c] = styles[row][c - n] }
        }
        for (c in col until minOf(col + n, columns)) {
            cells[row][c] = ' '
            styles[row][c] = TextStyle.encode(0xFFFFFF, 0x000000)
        }
    }

    /** Texte complet : historique + écran. */
    val transcriptText: String
        get() {
            val out = StringBuilder()
            for ((text, _) in history) out.append(text).append('\n')
            for (r in 0 until rows) out.append(String(cells[r]).trimEnd()).append('\n')
            return out.toString()
        }
        val out = StringBuilder()


    fun selectedText(x0: Int, y0: Int, x1: Int, y1: Int): String {
        val sb = StringBuilder()
        for (r in y0..y1) {
            if (r < 0 || r >= rows) continue
            val line = String(cells[r])
            val from = if (r == y0) x0.coerceIn(0, columns - 1) else 0
            val to = if (r == y1) x1.coerceIn(0, columns - 1) else columns - 1
            if (from <= to) sb.append(line.substring(from, to + 1).trimEnd()).append('\n')
        }
        return sb.toString()
    }

    /** Accès direct pour le rendu Canvas de TerminalView. */
    fun lineAt(r: Int): CharArray = cells[r]
    fun styleAt(r: Int): LongArray = styles[r]
}

/** Couleurs du terminal (fond/texte/curseur + palette 256). */
class TerminalColors {
    val mCurrentColors = IntArray(262)
    init {
        for (i in 0..255) mCurrentColors[i] = defaultColor(i)
        mCurrentColors[TextStyle.COLOR_INDEX_FOREGROUND] = 0xFFE9EEF8.toInt()
        mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND] = 0xFF0B0F17.toInt()
        mCurrentColors[TextStyle.COLOR_INDEX_CURSOR] = 0xFF22D3EE.toInt()
    }

    fun defaultColor(i: Int): Int {
        val palette = intArrayOf(
            0xFF000000.toInt(), 0xFFCD3131.toInt(), 0xFF05BC15.toInt(), 0xFFE5AB07.toInt(),
            0xFF024FD2.toInt(), 0xFFA935C8.toInt(), 0xFF22D3EE.toInt(), 0xFFE9EEF8.toInt(),
            0xFF3B4252.toInt(), 0xFFEA6962.toInt(), 0xFFA3BE8C.toInt(), 0xFFEBCA8B.toInt(),
            0xFF6F87C6.toInt(), 0xFFD1A0E8.toInt(), 0xFF7CDCFE.toInt(), 0xFFFFFFFF.toInt()
        )
        if (i < 16) return palette[i]
        if (i in 16..231) { // cube 6×6×6
            val v = i - 16
            val r = v / 36; val g = (v % 36) / 6; val b = v % 6
            fun level(x: Int) = if (x == 0) 0 else (x * 40 + 55)
            return 0xFF000000.toInt() or (level(r) shl 16) or (level(g) shl 8) or level(b)
        }
        val g = (i - 232) * 10 + 8 // gris
        return 0xFF000000.toInt() or (g shl 16) or (g shl 8) or g
    }
}
