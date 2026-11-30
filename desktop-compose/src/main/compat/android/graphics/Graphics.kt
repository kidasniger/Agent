package android.graphics
import androidx.compose.ui.graphics.decodeToImageBitmap


/** android.graphics.Color → conversions ARGB. */
object Color {
    const val WHITE: Int = -1
    const val BLACK: Int = -16777216
    const val TRANSPARENT: Int = 0
    @JvmStatic fun parseColor(hex: String): Int {
        val h = hex.removePrefix("#")
        return when (h.length) {
            6 -> 0xFF000000.toInt() or Integer.parseInt(h, 16)
            8 -> {
                val v = h.toLong(16)
                v.toInt()
            }
            else -> 0xFF000000.toInt()
        }
    }
    @JvmStatic fun rgb(r: Int, g: Int, b: Int): Int = 0xFF000000.toInt() or (r shl 16) or (g shl 8) or b
    @JvmStatic fun argb(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
    @JvmStatic fun alpha(c: Int): Int = (c shr 24) and 0xFF
    @JvmStatic fun red(c: Int): Int = (c shr 16) and 0xFF
    @JvmStatic fun green(c: Int): Int = (c shr 8) and 0xFF
    @JvmStatic fun blue(c: Int): Int = c and 0xFF

    /** RGB → HSV (tableau hsv[3] : h,s,v sur 0..1). */
    @JvmStatic fun colorToHSV(color: Int, hsv: FloatArray) {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val delta = max - min
        hsv[2] = max
        hsv[1] = if (max == 0f) 0f else if (delta == 0f) 0f else delta / max
        hsv[0] = when {
            delta == 0f -> 0f
            max == r -> 60f * (((g - b) / delta) % 6f)
            max == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        if (hsv[0] < 0f) hsv[0] += 360f
    }

    /** HSV → ARGB opaque. */
    @JvmStatic fun HSVToColor(hsv: FloatArray): Int {
        val h = hsv[0] % 360f
        val s = hsv[1].coerceIn(0f, 1f)
        val v = hsv[2].coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - kotlin.math.abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return argb(255, ((r + m) * 255f).toInt(), ((g + m) * 255f).toInt(), ((b + m) * 255f).toInt())
    }
}

/** Bitmap Android → java.awt.image.BufferedImage. */
class Bitmap(val image: java.awt.image.BufferedImage) {
    val width: Int get() = image.width
    val height: Int get() = image.height

    fun recycle() {}

    enum class Config { ARGB_8888, RGB_565 }
    class Matrix
    fun getPixel(x: Int, y: Int): Int = image.getRGB(x, y)
    fun setPixel(x: Int, y: Int, c: Int) { image.setRGB(x, y, c) }
    fun copy(config: Config, mutable: Boolean): Bitmap = Bitmap(image)
    fun compress(format: CompressFormat, quality: Int, stream: java.io.OutputStream): Boolean {
        runCatching {
            val name = when (format) {
                CompressFormat.PNG -> "png"
                CompressFormat.JPEG -> "jpg"
                CompressFormat.WEBP -> "webp"
                CompressFormat.WEBP_LOSSY -> "webp"
                else -> "png"
            }
            javax.imageio.ImageIO.write(image, name, stream)
        }
        return true
    }

    enum class CompressFormat { PNG, JPEG, WEBP, WEBP_LOSSY, WEBP_LOSSLESS }

    companion object {
        @JvmStatic fun createBitmap(w: Int, h: Int, config: Config): Bitmap =
            Bitmap(java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB))

        @JvmStatic fun createBitmap(src: Bitmap, x: Int, y: Int, w: Int, h: Int, m: Matrix? = null): Bitmap = src

        @JvmStatic fun createScaledBitmap(src: Bitmap, w: Int, h: Int, filter: Boolean): Bitmap {
            val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.drawImage(src.image, 0, 0, w, h, null)
            g.dispose()
            return Bitmap(img)
        }
    }
}

object BitmapFactory {
    class Options {
        var inJustDecodeBounds: Boolean = false
        var inSampleSize: Int = 1
        var outWidth: Int = 0
        var outHeight: Int = 0
        var inPreferredConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
    }

    @JvmStatic fun decodeFile(path: String, opts: Options? = null): Bitmap? {
        val img = runCatching { javax.imageio.ImageIO.read(java.io.File(path)) }.getOrNull() ?: return null
        opts?.outWidth = img.width; opts?.outHeight = img.height
        return if (opts?.inJustDecodeBounds == true) null else Bitmap(img)
    }

    @JvmStatic fun decodeStream(input: java.io.InputStream, outPadding: android.graphics.Rect? = null, opts: Options? = null): Bitmap? {
        val bytes = input.readBytes()
        if (opts?.inJustDecodeBounds == true) {
            val img = runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) }.getOrNull()
            opts.outWidth = img?.width ?: 0; opts.outHeight = img?.height ?: 0
            return null
        }
        val img = runCatching { javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) }.getOrNull() ?: return null
        opts?.outWidth = img.width; opts?.outHeight = img.height
        return Bitmap(img)
    }

    @JvmStatic fun decodeByteArray(bytes: ByteArray, offset: Int, length: Int, opts: Options? = null): Bitmap? =
        runCatching {
            val img = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(bytes)) ?: return null
            Bitmap(img)
        }.getOrNull()
}

class Rect {
    var left: Int = 0; var top: Int = 0; var right: Int = 0; var bottom: Int = 0
    constructor()
    constructor(l: Int, t: Int, r: Int, b: Int) { left = l; top = t; right = r; bottom = b }
    fun width(): Int = right - left
    fun height(): Int = bottom - top
}

class Canvas(val bmp: Bitmap) {
    private val g: java.awt.Graphics2D = bmp.image.createGraphics()
    fun drawBitmap(b: Bitmap, x: Float, y: Float, paint: Paint?) { g.drawImage(b.image, x.toInt(), y.toInt(), null) }
    fun drawText(text: String, x: Float, y: Float, paint: Paint) { g.color = java.awt.Color(paint.colorValue); g.font = paint.fontValue; g.drawString(text, x.toInt(), y.toInt()) }
    fun setBitmap(b: Bitmap) {}
    fun getWidth(): Int = bmp.image.width
    fun getHeight(): Int = bmp.image.height
}

open class Paint {
    var colorValue: Int = 0xFF000000.toInt()
    var fontValue: java.awt.Font? = null
    var textSizeValue: Float = 14f
    constructor()
    constructor(flags: Int) { antiAlias = (flags and ANTI_ALIAS_FLAG) != 0 }
    var color: Int
        get() = colorValue
        set(value) { colorValue = value }
    var textSize: Float
        get() = textSizeValue
        set(value) { textSizeValue = value }
    var antiAlias: Boolean = true
        set(value) { field = value }
    var typeface: Typeface?
        get() = Typeface.DEFAULT
        set(value) { fontValue = value?.font }
    fun measureText(text: String): Float = text.length * textSizeValue * 0.6f
    var isFakeBoldText: Boolean = false
    companion object { const val ANTI_ALIAS_FLAG = 1 }
}

class Typeface private constructor(val font: java.awt.Font) {
    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3
        @JvmStatic val DEFAULT: Typeface = Typeface(java.awt.Font("SansSerif", java.awt.Font.PLAIN, 12))
        @JvmStatic val DEFAULT_BOLD: Typeface = Typeface(java.awt.Font("SansSerif", java.awt.Font.BOLD, 12))
        @JvmStatic val SANS_SERIF: Typeface = DEFAULT
        @JvmStatic val SERIF: Typeface = Typeface(java.awt.Font("Serif", java.awt.Font.PLAIN, 12))
        @JvmStatic val MONOSPACE: Typeface = Typeface(java.awt.Font("Monospaced", java.awt.Font.PLAIN, 12))
        @JvmStatic fun create(family: String?, style: Int): Typeface =
            Typeface(java.awt.Font(family ?: "SansSerif", style, 12))
        @JvmStatic fun defaultFromStyle(style: Int): Typeface = DEFAULT
        @JvmStatic fun createFromAsset(am: android.content.res.AssetManager, path: String): Typeface? =
            runCatching {
                val stream = am.open(path)
                val f = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, stream)
                Typeface(f)
            }.getOrNull()
    }
}

class PdfDocument {
    class PageInfo
    class Page(val info: PageInfo) {
        val canvas: Canvas get() = Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
        fun finish() {}
    }
    fun startPage(info: PageInfo): Page = Page(info)
    fun writeTo(out: java.io.OutputStream, close: Boolean) {}
    fun close() {}
}


/** Bitmap android.graphics → ImageBitmap Compose (PNG → decodeToImageBitmap). */
fun Bitmap.asImageBitmap(): androidx.compose.ui.graphics.ImageBitmap {
    val out = java.io.ByteArrayOutputStream()
    javax.imageio.ImageIO.write(image, "png", out)
    return out.toByteArray().decodeToImageBitmap()
}
