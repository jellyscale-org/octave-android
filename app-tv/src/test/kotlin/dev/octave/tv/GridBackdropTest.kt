package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.ui.graphics.Color
import dev.octave.tv.grid.GridStripStrengthCache
import dev.octave.tv.grid.cacheGridStripStrengths
import dev.octave.tv.grid.gridOutgoingAlpha
import dev.octave.tv.home.HomeBackdropFrame
import dev.octave.tv.home.HomeShadeStrengths
import dev.octave.tv.home.HomeZone
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.pictures.Turn
import dev.octave.tv.title.stage.StagePicture
import dev.octave.tv.title.stage.StageSource
import dev.octave.tv.title.stage.StoredPicture
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.TitleColour
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import dev.octave.design.OctaveTokensTvDark as Tokens

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GridBackdropTest {
    @After
    fun cleanUp() {
        Pictures.forgetAll()
    }

    @Test
    fun outgoingPictureFadesOutOverGroundWhenNextTitleHasNoPicture() {
        // Picture to picture: outgoing stays at full so every mix remains readable.
        assertEquals(1f, gridOutgoingAlpha(hasIncomingPicture = true, progress = 0f), 0.001f)
        assertEquals(1f, gridOutgoingAlpha(hasIncomingPicture = true, progress = 0.5f), 0.001f)
        assertEquals(1f, gridOutgoingAlpha(hasIncomingPicture = true, progress = 1f), 0.001f)

        // Picture to no picture: outgoing fades smoothly from 1 to 0 over the title's ground.
        assertEquals(1f, gridOutgoingAlpha(hasIncomingPicture = false, progress = 0f), 0.001f)
        assertEquals(0.6f, gridOutgoingAlpha(hasIncomingPicture = false, progress = 0.4f), 0.001f)
        assertEquals(0f, gridOutgoingAlpha(hasIncomingPicture = false, progress = 1f), 0.001f)
    }

    @Test
    fun stripStrengthsAreCachedBeforePictureShowsAndClearedWithPictures() = runBlocking {
        val white = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.WHITE) }
        val black = Bitmap.createBitmap(192, 108, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.BLACK) }
        val tones = toneBounds(Tokens)
        val whiteCard = SampleCard("White", SampleKind.Film(2024), null, art = SampleArt(wide = "white.jpg"))
        val blackCard = SampleCard("Black", SampleKind.Film(2024), null, art = SampleArt(wide = "black.jpg"))
        val source = StageSource(ByteArray(0), { null }, StoredPicture(Turn.of(ByteArray(0)), 192, 108), android.graphics.Rect(0, 0, 192, 108), 192, 108)
        val whiteFrame = HomeBackdropFrame(whiteCard, HomeZone.Poster, StagePicture(white, source), TitleColour.Neutral, HomeShadeStrengths.Safe, false)
        val blackFrame = HomeBackdropFrame(blackCard, HomeZone.Poster, StagePicture(black, source), TitleColour.Neutral, HomeShadeStrengths.Safe, false)

        cacheGridStripStrengths("s", whiteFrame, 1920, 1080, rtl = false, higherContrast = false, tones, Color.White, Color.White)
        cacheGridStripStrengths("s", blackFrame, 1920, 1080, rtl = false, higherContrast = false, tones, Color.White, Color.White)

        val whiteStrength = GridStripStrengthCache.get("s", "white.jpg", 1920, 1080, rtl = false)
        val blackStrength = GridStripStrengthCache.get("s", "black.jpg", 1920, 1080, rtl = false)
        assertNotNull(whiteStrength)
        assertNotNull(blackStrength)
        assertTrue("white letters ${whiteStrength!!.letters} must exceed black ${blackStrength!!.letters}", whiteStrength.letters > blackStrength.letters)
        assertTrue("white filters ${whiteStrength.filters} must exceed black ${blackStrength.filters}", whiteStrength.filters > blackStrength.filters)

        Pictures.forgetAll()
        assertNull(GridStripStrengthCache.get("s", "white.jpg", 1920, 1080, rtl = false))
    }
}
