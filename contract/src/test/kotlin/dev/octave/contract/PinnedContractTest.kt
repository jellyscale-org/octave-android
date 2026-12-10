package dev.octave.contract

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

// Models.kt is kept by hand, so a new pin must not leave it behind.
class PinnedContractTest {
    private val published = Json.parseToJsonElement(File("../spec/contract/contract.json").readText()).jsonObject

    @Test
    fun everyActionInThePinIsAnAction() {
        val pinned = published.getValue("x-actions").jsonObject.keys
        assertEquals(pinned, Action.entries.map { it.wire }.toSet())
    }

    @Test
    fun everySchemaInThePinHasAModel() {
        val schemas =
            published
                .getValue("components")
                .jsonObject
                .getValue("schemas")
                .jsonObject.keys
        val missing = schemas.filter { name -> runCatching { Class.forName("dev.octave.contract.$name") }.isFailure }
        assertEquals(emptyList<String>(), missing)
    }
}
