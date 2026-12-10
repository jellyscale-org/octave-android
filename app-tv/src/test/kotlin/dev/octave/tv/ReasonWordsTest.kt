package dev.octave.tv

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

// Every refusal the pinned contract can send has Octave's words, so a new pin can't leave a reason unsaid.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ReasonWordsTest {
    private val contract = JSONObject(File("../spec/contract/contract.json").readText())
    private val strings = File("../design/src/main/res/values/strings.xml").readText()

    @Test
    fun everyPinnedReasonHasATitle() {
        val reasons =
            contract
                .getJSONObject("x-reasons")
                .keys()
                .asSequence()
                .toList()
        val missing = reasons.filterNot { reason -> strings.contains("name=\"${titleName(reason)}\"") }
        assertEquals(emptyList<String>(), missing)
    }

    private fun titleName(reason: String) = "reason_server_${reason.replace('-', '_')}_title"
}
