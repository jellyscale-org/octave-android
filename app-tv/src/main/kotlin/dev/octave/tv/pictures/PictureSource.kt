package dev.octave.tv.pictures

import android.content.res.AssetManager
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.IOException

// A picture as it is drawn: its name where its source keeps it, and its size on screen in pixels.
data class DrawnPicture(val name: String, val width: Int, val height: Int)

// What a source gave for one picture's name.
sealed interface Fetched {
    class Bytes(val bytes: ByteArray) : Fetched

    // The server can't send it just now, and says to try again: the same request may succeed shortly.
    data object Later : Fetched

    // No picture to draw: none by that name, or none could be read. The slot keeps its placeholder tone.
    data object Missing : Fetched
}

// Discrete thumbnail width presets supported by the v1 picture route.
internal const val PICTURE_TIER_SMALL = 300
internal const val PICTURE_TIER_MEDIUM = 600
internal const val PICTURE_TIER_LARGE = 1920

// Picks the smallest v1 width preset at least as wide as `widthPx`, or null to request the stored original for widths
// above 1920 px (such as 4K full-screen backdrops) so they never look soft.
internal fun pictureWidthTier(widthPx: Int): Int? = when {
    widthPx <= 0 -> null
    widthPx <= PICTURE_TIER_SMALL -> PICTURE_TIER_SMALL
    widthPx <= PICTURE_TIER_MEDIUM -> PICTURE_TIER_MEDIUM
    widthPx <= PICTURE_TIER_LARGE -> PICTURE_TIER_LARGE
    else -> null
}

// Where the pictures a library's titles name come from. Cancelling the caller stops the fetch.
fun interface PictureSource {
    suspend fun fetch(name: String): Fetched

    // Requests a sized thumbnail tier (300, 600, or 1920), falling back to the original when null or unsupported.
    suspend fun fetch(name: String, widthTier: Int?): Fetched = fetch(name)

    // Waits for any ahead-of-selection download of `name` to finish before taking a fetch slot.
    suspend fun awaitReady(name: String) {}

    // Fetches `name` at `widthTier` assuming `awaitReady(name)` has already returned.
    suspend fun fetchReady(name: String, widthTier: Int?): Fetched = fetch(name, widthTier)

    // Records that bytes from a sized request failed to decode so later loads go straight to the original.
    fun markSizedFailed(name: String, widthTier: Int) {}

    // Whose pictures these are, so two servers' pictures of one name are told apart. Empty for the app's own.
    val server: String get() = ""
}

// The sample's invented pictures, by their names in the app's `sample-art` assets.
class AssetPictures(private val assets: AssetManager) : PictureSource {
    // Read where the caller decodes: a sample picture is small and at hand.
    override suspend fun fetch(name: String): Fetched = try {
        Fetched.Bytes(assets.open("sample-art/$name").use { it.readBytes() })
    } catch (missing: IOException) {
        Fetched.Missing
    }
}

// A library whose titles name pictures nobody can fetch, as the contract's example answers do.
val NoPictures = PictureSource { Fetched.Missing }

// Where the screens' pictures come from: the shown library's own.
val LocalPictureSource = staticCompositionLocalOf { NoPictures }
