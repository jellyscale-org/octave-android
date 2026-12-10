package dev.octave.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.octave.tv.signin.QrCode
import dev.octave.tv.signin.qrModules
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LINK = "https://watch.example.com/tv#code=BDFG-HJKL"

// The QR code as the screen draws it, at its size on the code screen, reads back as the link, quiet zone and all.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class QrDrawnTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun theDrawnCodeReadsAsTheLink() {
        val modules = qrModules(LINK) ?: error("the link encodes")
        compose.setContent { QrCode(modules, "QR code", 152.dp) }

        val drawn = compose.onNode(hasContentDescription("QR code")).captureToImage().asAndroidBitmap()
        val pixels = IntArray(drawn.width * drawn.height)
        drawn.getPixels(pixels, 0, drawn.width, 0, 0, drawn.width, drawn.height)
        val source = RGBLuminanceSource(drawn.width, drawn.height, pixels)

        assertEquals(LINK, QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
    }
}
