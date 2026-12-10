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

// Where the pictures a library's titles name come from. Cancelling the caller stops the fetch.
fun interface PictureSource {
    suspend fun fetch(name: String): Fetched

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
