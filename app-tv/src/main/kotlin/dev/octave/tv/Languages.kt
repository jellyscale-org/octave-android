package dev.octave.tv

import java.util.Locale

// The language in the viewer's own, "French"; else the track's own name, trimmed, if it has one; else null.
internal fun languageNamed(tag: String?, name: String?, viewer: Locale): String? {
    val language = tag?.let(::localeOf)?.let { spokenName(it, viewer) }
    return language ?: name?.trim()?.takeIf { it.isNotEmpty() }
}

// The viewer's name for the language, or null where the locale data has none: it answers with the code itself then.
private fun spokenName(locale: Locale, viewer: Locale): String? {
    val language = locale.getDisplayLanguage(viewer)
    if (language.isBlank() || language == locale.language) return null
    return locale.getDisplayName(viewer).replaceFirstChar { it.titlecase(viewer) }
}

// The contract names a language by its ISO 639-3 code, "deu", "fra" and "nld" rather than the old aliases "ger", "fre"
// and "dut". Locale reads a tag's two-letter ISO 639-1 code and a three-letter one only where it knows it
// (https://developer.android.com/reference/java/util/Locale#forLanguageTag(java.lang.String)), so a three-letter code
// is first taken to the two-letter one the locale data has for it
// (https://developer.android.com/reference/java/util/Locale#getISO3Language()). A code neither names keeps its own, and
// nothing is claimed for it. The script and region the file gave are kept: "zho-Hant" reads "Chinese (Traditional)".
internal fun localeOf(tag: String): Locale {
    val language = tag.substringBefore('-')
    val known = if (language.length == 3) LANGUAGES_BY_ISO_3[language.lowercase()] else language
    if (known == null) return Locale.forLanguageTag(language)
    return Locale.forLanguageTag(known + tag.drop(language.length))
}

// Each two-letter code the locale data has, by the three-letter name it gives it. Built once, on first use.
internal val LANGUAGES_BY_ISO_3: Map<String, String> by lazy {
    Locale.getISOLanguages().mapNotNull { code ->
        val name: String? = runCatching { Locale.forLanguageTag(code).getISO3Language() }.getOrNull()
        if (name.isNullOrEmpty()) null else name to code
    }.toMap()
}
