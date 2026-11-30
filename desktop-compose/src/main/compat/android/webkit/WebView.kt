package android.webkit

/**
 * WebView Android → desktop : stub complet (rendu navigateur système côté
 * host ; PreviewPane utilise surtout loadUrl + callbacks). API conservée.
 */
open class WebView(context: android.content.Context) : android.view.View(context) {
    var settings: WebSettings = WebSettings()
    var webViewClient: WebViewClient? = null
    var webChromeClient: WebChromeClient? = null
    var tag: Any? = null
    private var currentUrl: String? = null

    val url: String? get() = currentUrl
    val isReady: Boolean get() = currentUrl != null

    fun loadUrl(url: String) {
        currentUrl = url
        webViewClient?.onPageStarted(this, url, null)
        webViewClient?.onPageFinished(this, url)
    }
    fun destroy() {}
    fun setInitialScale(pct: Int) {}
    override fun setBackgroundColor(color: Int) {}
    fun stopLoading() {}
    fun pauseTimers() {}
    fun resumeTimers() {}
    fun onPause() {}
    fun onResume() {}
    fun evaluateJavascript(script: String, resultCallback: ((String?) -> Unit)?) {}
    fun loadData(data: String, mimeType: String?, encoding: String?) {}
    fun loadDataWithBaseURL(baseUrl: String?, data: String, mimeType: String?, encoding: String?, historyUrl: String?) {}
    fun setLayoutParams(p: Any) {}
    fun goBack() {}
    fun goForward() {}
    fun reload() {}
}

class WebSettings {
    var useWideViewPort: Boolean = true
    var loadWithOverviewMode: Boolean = true
    var javaScriptEnabled: Boolean = true
    var domStorageEnabled: Boolean = true
    var builtInZoomControls: Boolean = true
    var displayZoomControls: Boolean = false
    var mixedContentMode: Int = 0
    var allowFileAccess: Boolean = true
    var allowContentAccess: Boolean = true
    var allowFileAccessFromFileURLs: Boolean = false
    var allowUniversalAccessFromFileURLs: Boolean = false
    var mediaPlaybackRequiresUserGesture: Boolean = true
    var cacheMode: Int = WebSettings.LOAD_DEFAULT
    fun setSupportZoom(v: Boolean) {}

    companion object {
        const val LOAD_DEFAULT = -1
        const val LOAD_NO_CACHE = 1
        const val MIXED_CONTENT_COMPATIBILITY_MODE = 0
        const val MIXED_CONTENT_ALWAYS_ALLOW = 1
    }
}

open class WebViewClient {
    open fun shouldOverrideUrlLoading(view: WebView?, url: String): Boolean = true
    open fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
    open fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {}
    open fun onPageFinished(view: WebView?, url: String?) {}
    open fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {}
    @Deprecated("legacy")
    open fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {}
    open fun onReceivedTitle(view: WebView?, title: String?) {}
}

open class WebChromeClient {
    open fun onConsoleMessage(m: ConsoleMessage): Boolean = false
    open fun onReceivedTitle(view: WebView?, title: String?) {}
    open fun onProgressChanged(view: WebView?, newProgress: Int) {}
}

class ConsoleMessage {
    fun message(): String = ""
    fun lineNumber(): Int = 0
    fun sourceId(): String = ""
    fun messageLevel(): MessageLevel = MessageLevel.DEBUG

    enum class MessageLevel { DEBUG, ERROR, INFO, LOG, TIP, WARNING }
}

open class WebResourceRequest {
    open val url: android.net.Uri get() = android.net.Uri.parse("")
}

open class WebResourceError {
    open val description: String get() = ""
    open val errorCode: Int get() = 0
}

object CookieManager {
    @JvmStatic fun getInstance(): CookieManager = this
    fun setAcceptCookie(accept: Boolean) {}
    fun removeAllCookies(cb: ((Boolean) -> Unit)? = null) {}
    fun setAcceptThirdPartyCookies(webView: WebView?, accept: Boolean) {}
    fun setCookie(url: String, value: String) {}
    fun getCookie(url: String): String? = null
    fun flush() {}
}

class MimeTypeMap {
    fun getMimeTypeFromExtension(ext: String): String? = MimeTable.of(ext)
    companion object {
        @JvmStatic private val singleton = MimeTypeMap()
        @JvmStatic fun getSingleton(): MimeTypeMap = singleton
    }
}

object MimeTable {
    private val map = mapOf(
        "html" to "text/html", "htm" to "text/html", "css" to "text/css",
        "js" to "application/javascript", "mjs" to "application/javascript",
        "json" to "application/json", "xml" to "application/xml", "txt" to "text/plain",
        "md" to "text/markdown", "csv" to "text/csv", "svg" to "image/svg+xml",
        "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg",
        "gif" to "image/gif", "webp" to "image/webp", "bmp" to "image/bmp",
        "ico" to "image/x-icon", "pdf" to "application/pdf", "zip" to "application/zip",
        "mp3" to "audio/mpeg", "wav" to "audio/wav", "mp4" to "video/mp4",
        "webm" to "video/webm", "woff" to "font/woff", "woff2" to "font/woff2",
        "ttf" to "font/ttf", "otf" to "font/otf", "wasm" to "application/wasm"
    )
    fun of(ext: String): String? = map[ext.lowercase()]
}
