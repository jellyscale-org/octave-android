package dev.octave.catalog

import okhttp3.HttpUrl

// The only shape a title's picture path takes, a poster's, a wide picture's, an episode still's or a chapter's. Matched
// as written, so nothing in it can name another host or folder, nor another kind.
private val picturePath = Regex("""/api/stream/[A-Za-z0-9]+/pictures/[A-Za-z0-9_-]+/(?:(?:poster|wide|still|chapter)/)?[A-Za-z0-9_-]{43}""")

// Discrete v1 routes carrying the picture kind segment (`poster`, `wide`, `still`) accept `w` and `format`. A chapter's
// picture is asked for as it is stored, already small, so that the server resizes nothing while a film plays.
private val sizedPicturePath = Regex("""/api/stream/[A-Za-z0-9]+/pictures/[A-Za-z0-9_-]+/(?:poster|wide|still)/[A-Za-z0-9_-]{43}""")

private val VALID_WIDTH_TIERS = setOf(300, 600, 1920)
private val VALID_FORMATS = setOf("webp", "jpeg", "png")

/**
 * Where a title's picture loads, on the origin of [server] (the signed-in server's address), as the player's media link
 * is resolved. Null when the title has none, or when [picture] is anything but a picture's path. When [width] is one
 * of the v1 discrete tiers (300, 600, 1920) on a three-segment v1 route, appends `w` (and optional `format`: webp, jpeg,
 * or png). It loads without the credential.
 */
fun pictureAddress(picture: String?, server: HttpUrl, width: Int? = null, format: String? = null): String? {
    if (picture == null || !picturePath.matches(picture)) return null
    val builder = server.newBuilder().encodedPath(picture)
    if (width != null && sizedPicturePath.matches(picture)) {
        require(width in VALID_WIDTH_TIERS) { "unsupported picture width tier: $width" }
        builder.addQueryParameter("w", width.toString())
        if (format != null) {
            require(format in VALID_FORMATS) { "unsupported picture format: $format" }
            builder.addQueryParameter("format", format)
        }
    }
    return builder.build().toString()
}
