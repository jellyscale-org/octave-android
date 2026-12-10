package dev.octave.tv.signin

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.WriterException
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.floor

// A camera needs four light modules round the code.
internal const val QUIET_MODULES = 4

// Past these the QR code's modules grow too small to read across a room: a longer link gets no QR code. Version 8 at
// error correction M holds 152 bytes; the length is checked first, so nothing long is ever encoded.
private const val MOST_LINK_CHARS = 150
private const val MOST_MODULES = 49

private val QR_CORNER = 12.tvDp

// The link as a QR code's modules, without the quiet zone, or null where it would be too dense to read or can't be
// encoded at all.
internal fun qrModules(link: String): BitMatrix? {
    if (link.length > MOST_LINK_CHARS) return null
    val modules = try {
        QRCodeWriter().encode(
            link,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    } catch (_: WriterException) {
        return null
    } catch (_: IllegalArgumentException) {
        return null
    }
    return modules.takeIf { it.width <= MOST_MODULES }
}

// Dark modules on a light square with four modules of light round them, each a whole number of pixels so a camera
// reads clean edges.
@Composable
internal fun QrCode(modules: BitMatrix, spoken: String, size: Dp, modifier: Modifier = Modifier) {
    val light = OctaveColors.textPrimary
    Canvas(
        modifier
            .size(size)
            .clearAndSetSemantics { contentDescription = spoken },
    ) {
        val across = modules.width + 2 * QUIET_MODULES
        val cell = floor(this.size.minDimension / across)
        val start = (this.size.minDimension - cell * modules.width) / 2
        drawRoundRect(light, cornerRadius = CornerRadius(QR_CORNER.toPx()))
        for (row in 0 until modules.height) {
            for (column in 0 until modules.width) {
                if (!modules[column, row]) continue
                drawRect(Color.Black, Offset(start + column * cell, start + row * cell), Size(cell, cell))
            }
        }
    }
}
