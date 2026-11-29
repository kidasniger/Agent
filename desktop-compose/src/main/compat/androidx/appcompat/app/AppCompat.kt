package androidx.appcompat.app

/** AppCompat → desktop : locale par application (délégué au réglage langue de l'app). */
object AppCompatDelegate {
    private var locales: androidx.core.os.LocaleListCompat = androidx.core.os.LocaleListCompat.getEmptyLocaleList()

    @JvmStatic fun getApplicationLocales(): androidx.core.os.LocaleListCompat = locales

    @JvmStatic fun setApplicationLocales(list: androidx.core.os.LocaleListCompat) {
        locales = list
        val tag = list.toLanguageTags()
        if (tag.isNotBlank()) {
            runCatching {
                val (lang, country) = tag.split("-").let { parts ->
                    parts.getOrNull(0) to parts.getOrNull(1)
                }
                val locale = if (country != null) java.util.Locale(lang, country) else java.util.Locale(lang)
                java.util.Locale.setDefault(locale)
            }
        }
    }
}

open class AppCompatActivity : android.content.Activity()
