package com.zagent.app.util

import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.loadSvgPainter
import java.io.File

/** Icône de la fenêtre desktop (SVG du dépôt Android si présent, sinon vide). */
fun desktopIcon(): Painter? = runCatching {
    val stream = Thread.currentThread().contextClassLoader?.getResourceAsStream("icon.svg")
    stream?.use { loadSvgPainter(it, androidx.compose.ui.unit.Density(1f)) }
}.getOrNull()
