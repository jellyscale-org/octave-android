package dev.octave.session

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// Plain ASCII as typed, before OkHttp can map look-alike or percent-encoded characters to another host.
// Spelled out because ignoring case would also match non-ASCII letters.
private val PLAIN_ASCII_START =
    Regex("""^[Hh][Tt][Tt][Pp][Ss]?://([A-Za-z0-9._-]+|\[[0-9A-Fa-f:.]+])(:[0-9]*)?([/?#]|\z)""")

/** A server the app may talk to. [url] may carry a base path. */
class ServerAddress private constructor(val url: HttpUrl) {
    override fun toString(): String = "ServerAddress([redacted])"

    companion object {
        /** Reads an address as a viewer typed it, scheme included. Nothing is sent. */
        fun parse(typed: String): ParsedAddress {
            val written = typed.trim()
            val host = PLAIN_ASCII_START.find(written)?.groupValues?.get(1) ?: return ParsedAddress.Invalid
            val url = written.toHttpUrlOrNull() ?: return ParsedAddress.Invalid
            // OkHttp rewrites some punycode labels to another name. Only an IPv6 literal may change its form.
            if (!host.startsWith("[") && !host.equals(url.host, ignoreCase = true)) return ParsedAddress.Invalid
            if (url.encodedQuery != null || url.encodedFragment != null) return ParsedAddress.Invalid
            if (url.isHttps) return ParsedAddress.Ready(ServerAddress(url))
            if (classOfHost(url.host) == HostClass.PUBLIC) return ParsedAddress.PublicPlainHttp
            return ParsedAddress.NeedsWarning(ServerAddress(url))
        }
    }
}

sealed interface ParsedAddress {
    class Ready(val address: ServerAddress) : ParsedAddress

    /** Plain HTTP to this device or the home network. Use [address] only after the viewer accepts a warning. */
    class NeedsWarning(val address: ServerAddress) : ParsedAddress

    /** Plain HTTP to anywhere else is never used. */
    data object PublicPlainHttp : ParsedAddress

    data object Invalid : ParsedAddress
}
