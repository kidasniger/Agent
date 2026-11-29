package android.content.pm

/** PackageManager Android → informations statiques de l'app desktop. */
open class PackageManager {
    open fun getPackageInfo(packageName: String, flags: Int): PackageInfo = PackageInfo()
    open fun getPackageArchiveInfo(archive: String, flags: Int): PackageInfo? = null
    fun canRequestPackageInstalls(): Boolean = true
    val signingInfo: SigningInfo? = null

    class PackageInfo {
        var versionName: String = com.zagent.app.BuildConfig.VERSION_NAME
        var versionCode: Int = com.zagent.app.BuildConfig.VERSION_CODE
        var longVersionCode: Long = com.zagent.app.BuildConfig.VERSION_CODE.toLong()
        var packageName: String = "com.zagent"
        var signatures: Array<Signature> = emptyArray()
        var signingInfo: SigningInfo? = null
    }
    class SigningInfo {
        val apkContentsSigners: Array<Signature> = emptyArray()
        fun hasMultipleSigners(): Boolean = false
        val signingCertificateHistory: Array<Signature> = emptyArray()
    }
    class Signature(val bytes: ByteArray) {
        fun toByteArray(): ByteArray = bytes
        fun toCharsString(): String = String(bytes)
    }

    companion object {
        const val GET_ACTIVITIES = 1
        const val GET_META_DATA = 128
        const val GET_SIGNATURES = 64
        const val GET_SIGNING_CERTIFICATES = 134217728
    }
}

/** ActivityInfo → orientations Android. */
class ActivityInfo {
    companion object {
        const val SCREEN_ORIENTATION_SENSOR_LANDSCAPE = 6
        const val SCREEN_ORIENTATION_LANDSCAPE = 0
        const val SCREEN_ORIENTATION_UNSPECIFIED = -1
    }
}

open class ApplicationInfo {
    val targetSdkVersion: Int = 34
}

class ServiceInfo {
    companion object { const val FOREGROUND_SERVICE_TYPE_DATA_SYNC = 0x100 }
}

object Manifest {
    object permission {
        const val POST_NOTIFICATIONS = "android.permission.POST_NOTIFICATIONS"
        const val RECORD_AUDIO = "android.permission.RECORD_AUDIO"
    }
}

typealias PackageInfo = PackageManager.PackageInfo
