package dev.octave.tv.settings

import android.content.res.AssetManager

// What ships in Octave for Android TV, with its licence: checked against the release APK's files and R8's mapping;
// check again when a dependency changes. Each text is in the APK's assets: Octave's own under licences/, FFmpeg's
// from the Player library and the fonts' from the design library. Names and licence names are proper names, so they
// are not translated.
internal data class Licence(val name: String, val licence: String, val texts: List<String>)

private const val APACHE = "licences/apache-2.0.txt"
private const val MIT = "licences/mit.txt"

internal val LICENCES = listOf(
    Licence("Octave", "GNU General Public License 3.0 or later", listOf("licences/octave.txt", "licences/gpl-3.0.txt")),
    Licence(
        "FFmpeg 9.1",
        "GNU Lesser General Public License 2.1 or later",
        listOf("ffmpeg/NOTICE.txt", "ffmpeg/COPYING.LGPLv2.1"),
    ),
    Licence("dolby_vision 3.5.0", "MIT License", listOf("licences/dolby-vision.txt", MIT)),
    Licence(
        "Rust Standard Library 1.101.0",
        "MIT License, Unicode License v3 and zlib License",
        listOf("licences/rust.txt", MIT, "licences/unicode-3.0.txt"),
    ),
    Licence("Android Jetpack, with Compose, Media3 and DataStore", "Apache License 2.0", listOf("licences/androidx.txt", APACHE)),
    Licence("Kotlin and its kotlinx libraries", "Apache License 2.0", listOf("licences/kotlin.txt", APACHE)),
    Licence("Guava", "Apache License 2.0", listOf("licences/guava.txt", APACHE)),
    Licence("OkHttp", "Apache License 2.0", listOf("licences/okhttp.txt", APACHE)),
    Licence("Okio", "Apache License 2.0", listOf("licences/okio.txt", APACHE)),
    Licence("ZXing", "Apache License 2.0", listOf("licences/zxing.txt", APACHE)),
    Licence("Protocol Buffers, inside DataStore", "BSD 3-Clause License", listOf("licences/protobuf.txt")),
    Licence(
        "Public Suffix List, inside OkHttp",
        "Mozilla Public License 2.0",
        listOf("licences/public-suffix-list.txt", "licences/mpl-2.0.txt"),
    ),
    Licence("Phosphor Icons 2.1.1", "MIT License", listOf("icons/phosphor/LICENSE")),
    Licence("Geist", "SIL Open Font License 1.1", listOf("fonts/geist/OFL.txt")),
    Licence("Geist Serif", "SIL Open Font License 1.1", listOf("fonts/geistserif/OFL.txt")),
)

// A licence's words as paragraphs: the line breaks of a plain-text file mean nothing on a TV, so each paragraph is
// one run of words; blank lines part them.
internal fun licenceText(assets: AssetManager, licence: Licence): String =
    licence.texts.joinToString("\n\n") { path -> reflow(assets.open(path).bufferedReader().use { it.readText() }) }

internal fun reflow(text: String): String = text
    .replace("\r\n", "\n")
    .split(Regex("\n[ \t\u000C]*\n"))
    .map { paragraph -> paragraph.lines().map(String::trim).filter(::isWords).joinToString(" ") }
    .filter(String::isNotEmpty)
    .joinToString("\n\n")

// A line of a plain-text file that holds words, not a rule drawn under a heading.
private fun isWords(line: String): Boolean = line.isNotEmpty() && !line.all { it == '=' || it == '-' }
