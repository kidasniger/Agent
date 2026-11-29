package android.net

/** Uri Android → wrapper de String opaque, avec helpers Android usuels. */
class Uri private constructor(val raw: String) {
    override fun toString(): String = raw

    val scheme: String? get() = raw.substringBefore(":", "").takeIf { raw.contains("://") }
    val path: String? get() = raw.substringAfter("://", raw).substringBefore("?").takeIf { raw.contains("://") }
    val host: String? get() = if (raw.contains("://")) raw.substringAfter("://").substringBefore("/") else null
    val lastPathSegment: String? get() = path?.substringAfterLast("/")
    val authority: String? get() = host

    fun getQueryParameter(key: String): String? = null

    companion object {
        @JvmStatic fun parse(s: String): Uri = Uri(s)
        @JvmStatic fun fromParts(scheme: String?, ssp: String?, fragment: String?): Uri =
            Uri(if (scheme != null) "$scheme:$ssp" else (ssp ?: ""))
        @JvmStatic fun fromFile(file: java.io.File): Uri =
            Uri("file://" + file.absolutePath.replace(" ", "%20"))
        @JvmStatic fun encode(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")
        @JvmStatic fun encode(s: String, encoding: String?): String =
            java.net.URLEncoder.encode(s, encoding ?: "UTF-8")
        @JvmStatic fun encode(s: String, allow: Char): String =
            java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")
                .replace("%2F", "/")
        @JvmStatic fun decode(s: String): String = java.net.URLDecoder.decode(s, "UTF-8")
    }
}

/** ConnectivityManager → toujours en ligne sur desktop. */
class ConnectivityManager {
    val activeNetwork: Network? = Network()
    fun isNetworkMetered(): Boolean = false
    fun registerDefaultNetworkCallback(cb: NetworkCallback) {}
    fun unregisterNetworkCallback(cb: NetworkCallback) {}

    class Network
    open class NetworkCallback {
        open fun onAvailable(network: Network) {}
        open fun onLost(network: Network) {}
    }

    fun getNetworkCapabilities(network: Network?): NetworkCapabilities? = NetworkCapabilities()

    class NetworkCapabilities {
        val capabilities: IntArray = intArrayOf(NET_CAPABILITY_INTERNET)
        fun hasTransport(t: Int): Boolean = true
        fun hasCapability(c: Int): Boolean = true
        fun hasCapabilities(vararg caps: Int): Boolean = true
        companion object {
            const val NET_CAPABILITY_INTERNET = 12
            const val TRANSPORT_WIFI = 1
            const val TRANSPORT_CELLULAR = 0
        }
    }
}

typealias NetworkCapabilities = ConnectivityManager.NetworkCapabilities
typealias Network = ConnectivityManager.Network
typealias NetworkCallback = ConnectivityManager.NetworkCallback
