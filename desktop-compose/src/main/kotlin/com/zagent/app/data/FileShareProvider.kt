package com.zagent.app.data

import android.content.Context
import java.io.File

/**
 * FileProvider Android → desktop : simple fabrique d'Uri file://.
 * (La classe mère Android est un ContentProvider système, sans équivalent
 * desktop ; l'API getUriForFile est fournie par androidx.core.content.)
 */
class FileShareProvider {
    companion object {
        @JvmStatic
        fun getUriForFile(context: Context, authority: String, file: File): android.net.Uri =
            androidx.core.content.FileProvider.getUriForFile(context, authority, file)
    }
}
