package dev.octave.catalog

import okhttp3.HttpUrl

// The only shape a title's picture path takes, a poster's, a wide picture's or an episode still's. Matched as written,
// so nothing in it can name another host or folder, nor a kind other than a poster, a wide picture or a still.
private val picturePath = Regex("""/api/stream/[A-Za-z0-9]+/pictures/[A-Za-z0-9_-]+/(?:(?:poster|wide|still)/)?[A-Za-z0-9_-]{43}""")

/**
 * Where a title's picture loads, on the origin of [server] (the signed-in server's address), as the player's media link
 * is resolved. Null when the title has none, or when [picture] is anything but a picture's path. It loads without the
 * credential.
 */
fun pictureAddress(picture: String?, server: HttpUrl): String? {
    if (picture == null || !picturePath.matches(picture)) return null
    return server.newBuilder().encodedPath(picture).build().toString()
}
