package dev.octave.tv

import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Loaded
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeParallelLoadTest {
    @Test
    fun homeFetchesFilmsAndShowsInParallel() {
        val bothArrived = CountDownLatch(2)
        val catalog = Catalog { path, _ ->
            bothArrived.countDown()
            assertTrue("Expected films and shows to load in parallel ($path)", bothArrived.await(5, TimeUnit.SECONDS))
            when (path) {
                "/api/v1/films" -> ServerAnswer.Answer(
                    200,
                    """{"films":[{"id":"f-1","label":null,"name":"Copper Sky","poster":null,"widePicture":null,"year":2023}],"next":null}""",
                )
                "/api/v1/shows" -> ServerAnswer.Answer(
                    200,
                    """{"shows":[{"id":"s-1","name":"Saltmarsh","poster":null,"widePicture":null,"year":2024}],"next":null}""",
                )
                else -> ServerAnswer.NoAnswer
            }
        }

        val result = CatalogLibrary(catalog).home() as Loaded.Ready
        assertEquals(listOf("Copper Sky", "Saltmarsh"), result.value.single().cards.map { it.title })
    }
}
