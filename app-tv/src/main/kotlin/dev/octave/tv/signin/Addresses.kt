package dev.octave.tv.signin

import dev.octave.session.ServerAddress

private const val HTTPS = "https://"

// An address typed without a scheme is an https one: "media.example.com" is what the hint asks for.
internal fun withScheme(typed: String): String {
    val written = typed.trim()
    if (written.contains("://")) return written
    return HTTPS + written
}

// An address as a viewer reads it: https is left out, plain http shown, and no lone slash at the end.
internal fun shownAddress(address: ServerAddress): String =
    address.url.toString().removeSuffix("/").removePrefix(HTTPS)

// The QR code's link: the approval page with the code in its fragment, which no browser sends to a server.
internal fun approvalLink(page: ServerAddress, code: String): String =
    page.url.newBuilder().fragment("code=$code").build().toString()
