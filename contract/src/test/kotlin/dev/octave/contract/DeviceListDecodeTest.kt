package dev.octave.contract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceListDecodeTest {
    private val first = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
    private val second = "9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12"

    private fun device(
        id: String? = first,
        name: String? = "Chrome on macOS",
        app: String = "web",
        current: Boolean = false,
    ): String {
        val idField = if (id == null) "" else "\"id\":\"$id\","
        val nameField = if (name == null) "\"name\":null," else "\"name\":\"$name\","
        return """{$idField"app":"$app",$nameField"current":$current,""" +
            """"signedInAt":"2026-12-09T12:00:00Z","lastUsedAt":"2026-12-16T12:00:00Z"}"""
    }

    private fun list(vararg rows: String): String = """{"devices":[${rows.joinToString(",")}]}"""

    @Test
    fun aDeviceListKeepsOnlyUuidRowsAndDropsDuplicates() {
        val decoded = decodeDeviceList(
            list(
                device(),
                device(id = "not-a-uuid"),
                device(id = null),
                device(id = second, name = null),
                device(id = first.uppercase(), name = "Duplicate by case"),
            ),
        ).devices

        assertEquals(listOf(first, second), decoded.map { it.id })
        assertEquals("Chrome on macOS", decoded.first().name)
    }

    @Test
    fun aRowThatIsNotAnObjectIsAMalformedAnswer() {
        assertThrows(IllegalArgumentException::class.java) {
            decodeDeviceList("""{"devices":["not an object"]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decodeDeviceList(list(device(), "123"))
        }
    }

    @Test
    fun aMalformedOrWrongShapeListGivesNoAnswer() {
        assertThrows(IllegalArgumentException::class.java) { decodeDeviceList("{not json") }
        assertThrows(IllegalArgumentException::class.java) { decodeDeviceList("[]") }
        assertThrows(IllegalArgumentException::class.java) { decodeDeviceList("""{"devices":"no"}""") }
        assertThrows(IllegalArgumentException::class.java) {
            decodeDeviceList("""{"devices":[{"id":"$first","app":"web","name":7,"current":false,"signedInAt":"x","lastUsedAt":"y"}]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            decodeDeviceList("""{"devices":[{"id":"$first","app":"web","name":null,"current":"false","signedInAt":"x","lastUsedAt":"y"}]}""")
        }
    }
}
