package coil3.request

/**
 * ImageRequest Coil → data opaque (chemin ou Uri) sur desktop.
 * L'API Builder().data(x).build() est conservée.
 */
class ImageRequest private constructor(val data: Any) {
    class Builder(private val context: Any?) {
        private var value: Any = ""
        fun data(d: Any): Builder { value = d; return this }
        fun build(): ImageRequest = ImageRequest(value)
    }
}
