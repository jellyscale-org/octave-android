package dev.octave.tv

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.octave.tv.signin.Approval
import dev.octave.tv.signin.HostLookup
import dev.octave.tv.signin.QUIET_MODULES
import dev.octave.tv.signin.approvalFor
import dev.octave.tv.signin.qrModules
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val WHITE = 0xFFFFFF
private const val SCALE = 4

// What the QR code on the TV opens: the server's approval page with the code after #code=, which no browser sends,
// and only where the page could be the server's own address.
class ApprovalLinkTest {
    @After
    fun restore() {
        HostLookup.lookup = systemLookup
    }

    @Test
    fun theQrCodeOpensTheApprovalPageWithTheCode() {
        val approval = linked("https://watch.example.com/tv")

        assertEquals("watch.example.com/tv", approval.page)
        assertEquals("https://watch.example.com/tv#code=BDFG-HJKL", decode(approval))
    }

    @Test
    fun onlyHttpsOrPlainHttpWhoseNameStaysAtHomeIsLinked() {
        namesResolveTo("192.168.1.30")
        listOf("https://watch.example.com/tv", "http://watch.home.arpa/tv", "http://192.168.1.20:8096/tv").forEach {
            linked(it)
        }
        listOf("http://watch.example.com/tv", "octave://approve", "javascript:alert(1)", "", "https://x.example/tv#a")
            .forEach { assertEquals(it, Approval.NotAtHome, approvalOf(it)) }
        namesResolveTo("192.168.1.30", "203.0.113.7")
        assertEquals(Approval.NotAtHome, approvalOf("http://watch.home.arpa/tv"))
        namesDontResolve()
        assertEquals(Approval.NotAtHome, approvalOf("http://watch.home.arpa/tv"))
    }

    // Too long to read across a room, or to encode at all: no QR code, and nothing thrown.
    @Test
    fun aLinkTooLongForAQrCodeIsNotLinked() {
        assertNull(qrModules("https://watch.example.com/" + "a".repeat(2_400)))
        assertNull(qrModules("https://watch.example.com/" + "a".repeat(140)))
        assertEquals(Approval.Unusable, approvalOf("https://watch.example.com/" + "tv/".repeat(800)))
        assertEquals(Approval.Unusable, approvalOf(APPROVAL_PAGE, code = "BDFG-".repeat(600)))
    }

    private fun approvalOf(page: String, code: String = FIRST_CODE): Approval =
        runBlocking { approvalFor(waiting(code, page)) }

    private fun linked(page: String): Approval.Linked {
        val approval = approvalOf(page)
        assertTrue("$page is not linked", approval is Approval.Linked)
        return approval as Approval.Linked
    }

    // Reads the modules back as a camera would, with the quiet zone the screen draws round them.
    private fun decode(approval: Approval.Linked): String {
        val modules = approval.modules
        val side = (modules.width + 2 * QUIET_MODULES) * SCALE
        val pixels = IntArray(side * side) { index ->
            val column = index % side / SCALE - QUIET_MODULES
            val row = index / side / SCALE - QUIET_MODULES
            val inside = column in 0 until modules.width && row in 0 until modules.height
            if (inside && modules[column, row]) 0 else WHITE
        }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(side, side, pixels)))).text
    }
}
