package androidx.security.crypto

import android.content.Context
import android.content.SharedPreferences

/**
 * EncryptedSharedPreferences Android → préférences fichier JSON sur desktop.
 * Le coffre-fort Android MasterKey/AES-GCM devient un fichier local dans
 * ~/.zagent/prefs/zagent_secure_prefs.json (les données restent chez l'utilisateur ;
 * sur desktop l'OS protège déjà le profil utilisateur, aucune clé Tink requise).
 * L'API (create/builder) est conservée à l'identique pour ne pas modifier l'app.
 */
object EncryptedSharedPreferences {
    object PrefKeyEncryptionScheme { const val AES256_SIV = "AES256_SIV" }
    object PrefValueEncryptionScheme { const val AES256_GCM = "AES256_GCM" }

    @JvmStatic
    fun create(
        context: Context,
        fileName: String,
        masterKey: MasterKey,
        prefKeyEncryptionScheme: String,
        prefValueEncryptionScheme: String
    ): SharedPreferences = context.getSharedPreferences(fileName, android.content.MODE_PRIVATE)
}

/** MasterKey Android → valeur symbolique desktop. */
class MasterKey private constructor(val alias: String) {
    class Builder(private val context: Context) {
        private var scheme: KeyScheme? = null
        fun setKeyScheme(s: KeyScheme): Builder { scheme = s; return this }
        fun build(): MasterKey = MasterKey("_default_master_")
    }
    enum class KeyScheme { AES256_GCM }
}
