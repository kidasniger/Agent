package androidx.core.content

import java.io.File

/** FileProvider Android → Uri file:// sur desktop. */
open class FileProvider {
    companion object {
        @JvmStatic fun getUriForFile(context: android.content.Context, authority: String, file: File): android.net.Uri =
            android.net.Uri.parse("file://" + file.absolutePath.replace(" ", "%20"))
    }
}

/** ServiceCompat → startForeground no-op. */
object ServiceCompat {
    @JvmStatic fun startForeground(service: android.app.Service, id: Int, notification: android.app.Notification, type: Int) {}
}
