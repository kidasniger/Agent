package coil3.compose

import androidx.compose.runtime.Composable
import androidx.compose.foundation.Image
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.res.loadImageBitmap
import java.io.File

/**
 * Coil (coil3) desktop → chargement javax.imageio en ImageBitmap Compose.
 * L'API AsyncImage(model, contentDescription, modifier, contentScale) est
 * conservée ; le modèle est une String (chemin de fichier) ou un ImageRequest.
 */
@Composable
fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit
) {
    val painter = coilPainter(model)
    Image(
        painter = painter ?: uniformColorPainter(),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale
    )
}

@Composable
private fun coilPainter(model: Any?): androidx.compose.ui.graphics.painter.Painter? {
    if (model == null) return null
    return androidx.compose.runtime.remember(model) {
        val path = when (model) {
            is coil3.request.ImageRequest -> model.data.toString()
            is String -> model
            is File -> model.absolutePath
            else -> model.toString()
        }.removePrefix("file://")
        runCatching {
            val bytes = File(path).readBytes()
            androidx.compose.ui.res.loadImageBitmap(bytes.inputStream()) as androidx.compose.ui.graphics.painter.Painter
        }.getOrNull()
    }
}

@Composable
private fun uniformColorPainter(): androidx.compose.ui.graphics.painter.Painter =
    androidx.compose.ui.graphics.painter.ColorPainter(
        androidx.compose.ui.graphics.Color(0xFF14141C)
    )
