package androidx.core.os

/** LocaleListCompat → liste de tags de langue. */
class LocaleListCompat private constructor(private val tags: List<String>) {
    fun toLanguageTags(): String = tags.joinToString(",")
    fun isEmpty(): Boolean = tags.isEmpty()
    fun get(i: Int): java.util.Locale? = tags.getOrNull(i)?.let { t ->
        val p = t.split("-")
        if (p.size > 1) java.util.Locale(p[0], p[1]) else java.util.Locale(p[0])
    }

    companion object {
        @JvmStatic fun getEmptyLocaleList(): LocaleListCompat = LocaleListCompat(emptyList())
        @JvmStatic fun forLanguageTags(tags: String): LocaleListCompat =
            LocaleListCompat(tags.split(",").filter { it.isNotBlank() })
        @JvmStatic fun create(vararg locales: java.util.Locale): LocaleListCompat =
            LocaleListCompat(locales.map { it.toLanguageTag() })
    }
}
