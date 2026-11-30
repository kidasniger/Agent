package android.graphics.pdf

import android.graphics.Bitmap
import android.graphics.Canvas

/**
 * PdfDocument Android → desktop : l'API est conservée (PageInfo.Builder,
 * Page, canvas, writeTo) ; writeTo exporte la page en PNG (repli documenté,
 * la fenêtre desktop n'a pas le moteur PDF d'Android).
 */
class PdfDocument {
    class PageInfo private constructor(val width: Int, val height: Int, val pageNumber: Int) {
        class Builder(widthPx: Int, heightPx: Int, pageNumber: Int) {
            private var w = widthPx; private var h = heightPx; private var n = pageNumber
            fun setPageRect(left: Int, top: Int, right: Int, bottom: Int): Builder = this
            fun setContentRect(left: Int, top: Int, right: Int, bottom: Int): Builder = this
            fun build(): PageInfo = PageInfo(w, h, n)
            fun create(): PageInfo = PageInfo(w, h, n)
        }
    }

    class Page internal constructor(val info: PageInfo, val canvas: Canvas) {
        fun finish() {}
    }

    private val pages = java.util.concurrent.CopyOnWriteArrayList<Pair<Bitmap, Canvas>>()

    fun finishPage(page: Page) {}

    fun startPage(info: PageInfo): Page {
        val bmp = Bitmap.createBitmap(info.width, info.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        pages.add(bmp to canvas)
        return Page(info, canvas)
    }

    fun writeTo(out: java.io.OutputStream): Boolean {
        runCatching { javax.imageio.ImageIO.write(pages.first().first.image, "png", out) }
        return true
    }

    fun close() {}
}
