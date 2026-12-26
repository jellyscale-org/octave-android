package dev.octave.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

// What a view draws on nothing, pixel by pixel.
internal class Drawn private constructor(private val width: Int, private val pixels: IntArray) {
    fun isBlank() = pixels.all { it == Color.TRANSPARENT }

    fun shows(color: Int) = pixels.any { it == color }

    fun colors(): Set<Int> = pixels.filterTo(mutableSetOf()) { it != Color.TRANSPARENT }

    fun opaquePixels() = pixels.count { Color.alpha(it) == 255 }

    // The smallest box around everything drawn.
    fun bounds(): Rect {
        val drawn = pixels.indices.filter { pixels[it] != Color.TRANSPARENT }
        return Rect(drawn.minOf { it % width }, drawn.first() / width, drawn.maxOf { it % width } + 1, drawn.last() / width + 1)
    }

    // Of the pixels where the picture lies, each as red, green, blue and alpha.
    fun pixelsSha256(picture: SubtitlePicture): String {
        val bytes = ByteArrayOutputStream()
        for (row in picture.y until picture.y + picture.height) {
            for (column in picture.x until picture.x + picture.width) {
                val pixel = pixels[row * width + column]
                listOf(Color.red(pixel), Color.green(pixel), Color.blue(pixel), Color.alpha(pixel)).forEach(bytes::write)
            }
        }
        return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun of(view: ViewGroup, width: Int, height: Int): Drawn {
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, height)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            return Drawn(width, pixels)
        }
    }
}

internal fun solid(color: Int, width: Int, height: Int, format: Bitmap.CompressFormat): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    return ByteArrayOutputStream().also { bitmap.compress(format, 100, it) }.toByteArray()
}

// Opaque white, with 16 bits a channel: twice the memory of 8 once decoded.
internal fun deepPng(width: Int, height: Int): ByteArray {
    val header = bytes {
        writeInt(width)
        writeInt(height)
        write(byteArrayOf(16, 6, 0, 0, 0))
    }
    val row = byteArrayOf(0) + ByteArray(width * 8) { -1 }
    val pixels = ByteArrayOutputStream().also { packed -> DeflaterOutputStream(packed).use { open -> repeat(height) { open.write(row) } } }
    return bytes {
        write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        writeChunk("IHDR", header)
        writeChunk("IDAT", pixels.toByteArray())
        writeChunk("IEND", ByteArray(0))
    }
}

private fun DataOutputStream.writeChunk(name: String, content: ByteArray) {
    val named = name.toByteArray() + content
    writeInt(content.size)
    write(named)
    writeInt(CRC32().apply { update(named) }.value.toInt())
}

private fun bytes(write: DataOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { DataOutputStream(it).write() }.toByteArray()
