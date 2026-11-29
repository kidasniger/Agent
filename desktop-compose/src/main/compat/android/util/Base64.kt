package android.util

/** Base64 Android (NO_WRAP) → java.util.Base64 sans wrap. */
object Base64 {
    const val NO_WRAP: Int = 2
    const val DEFAULT: Int = 0

    @JvmStatic fun encodeToString(bytes: ByteArray, flags: Int): String =
        java.util.Base64.getEncoder().encodeToString(bytes) // getEncoder() ne wrappe jamais
    @JvmStatic fun decode(str: String, flags: Int): ByteArray = java.util.Base64.getDecoder().decode(str)
    @JvmStatic fun encode(bytes: ByteArray, flags: Int): ByteArray = java.util.Base64.getEncoder().encode(bytes)
}

/** Log Android → stderr. */
object Log {
    @JvmStatic fun d(tag: String, msg: String): Int = 0
    @JvmStatic fun i(tag: String, msg: String): Int = 0
    @JvmStatic fun w(tag: String, msg: String): Int = 0
    @JvmStatic fun w(tag: String, msg: String, t: Throwable?): Int = 0
    @JvmStatic fun e(tag: String, msg: String): Int { System.err.println("W/$tag: $msg"); return 0 }
    @JvmStatic fun e(tag: String, msg: String, t: Throwable?): Int { System.err.println("E/$tag: $msg ${t?.message}"); return 0 }
    @JvmStatic fun println(priority: Int, tag: String, msg: String): Int = 0
    val ERROR: Int = 6
    val WARN: Int = 5
    val INFO: Int = 4
    val DEBUG: Int = 3
    val VERBOSE: Int = 2
    @JvmStatic fun v(tag: String, msg: String): Int = 0
    @JvmStatic fun v(tag: String, msg: String, t: Throwable?): Int = 0
}
