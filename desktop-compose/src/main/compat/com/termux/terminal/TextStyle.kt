package com.termux.terminal

/**
 * TextStyle Termux — constantes de l'API consommées par TerminalController :
 * indices des couleurs spéciales (256/258/260) et attributs SGR.
 * Encodage d'une cellule (64 bits, comme Termux) :
 *   bits 40..63 = fg (24 bits), bits 16..39 = bg (24 bits), bits 0..15 = attributs.
 */
object TextStyle {
    // Indices de couleurs spéciales (API Termux réelle).
    const val COLOR_INDEX_FOREGROUND = 256
    const val COLOR_INDEX_BACKGROUND = 258
    const val CURSOR_COLOR_INDEX = 260
    const val COLOR_INDEX_CURSOR = 260

    // Attributs (bits 0..15 du style Long).
    const val BOLD: Int = 0x0001
    const val ITALIC: Int = 0x0002
    const val UNDERLINE: Int = 0x0004
    const val INVERSE: Int = 0x0008
    const val DIM: Int = 0x0010

    /** Style « par défaut » (fg blanc, fond noir). */
    const val DEFAULT: Long = (0xFFFFFFL shl 40) or (0x000000L shl 16)

    /** Encode fg/bg 24 bits + attributs en un Long. */
    fun encode(fg: Int, bg: Int, attrs: Int = 0): Long =
        ((fg.toLong() and 0xFFFFFF) shl 40) or ((bg.toLong() and 0xFFFFFF) shl 16) or (attrs.toLong() and 0xFFFF)

    fun foreColor(style: Long): Int = ((style shr 40) and 0xFFFFFF).toInt()
    fun backColor(style: Long): Int = ((style shr 16) and 0xFFFFFF).toInt()
    fun attributes(style: Long): Int = (style and 0xFFFF).toInt()

    /** Remplace la couleur de premier plan (index palette ou RGB 24 bits). */
    fun withFg(style: Long, fg: Int): Long =
        (style and (0xFFFFFFL shl 40).inv()) or ((fg.toLong() and 0xFFFFFF) shl 40)

    /** Remplace la couleur de fond. */
    fun withBg(style: Long, bg: Int): Long =
        (style and (0xFFFFFFL shl 16).inv()) or ((bg.toLong() and 0xFFFFFF) shl 16)
}
