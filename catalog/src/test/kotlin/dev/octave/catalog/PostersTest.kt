package dev.octave.catalog

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class PostersTest {
    private val server = "https://films.example.test:8443/base".toHttpUrl()
    private val contract = File("../spec/contract/contract.json").readText()
    private val published = Regex(""""poster": ?"(/api/stream/[^"]+)"""")
        .findAll(contract)
        .map { it.groupValues[1] }
        .toList()
    private val publishedWide = Regex(""""link": ?"([^"]*pictures[^"]*)"""")
        .findAll(contract)
        .map { it.groupValues[1] }
        .toList()

    @Test
    fun aPublishedPosterLoadsFromTheSignedInServer() {
        assertFalse(published.isEmpty())
        for (poster in published) {
            assertEquals("https://films.example.test:8443$poster", pictureAddress(poster, server))
        }
    }

    @Test
    fun aPublishedWidePicturesPathLoadsFromTheSignedInServer() {
        assertFalse(publishedWide.isEmpty())
        for (wide in publishedWide) {
            assertEquals("https://films.example.test:8443$wide", pictureAddress(wide, server))
        }
    }

    @Test
    fun anEpisodeStillsPathLoadsFromTheSignedInServer() {
        val still = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        assertEquals("https://films.example.test:8443$still", pictureAddress(still, server))
    }

    @Test
    fun aPosterUnderItsOwnFolderLoadsFromTheSignedInServer() {
        val poster = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/poster/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        assertEquals("https://films.example.test:8443$poster", pictureAddress(poster, server))
    }

    // Loaded while a film plays, so the server is never asked to resize one.
    @Test
    fun aPublishedChaptersPictureLoadsAsItIsStoredWhateverWidthIsAsked() {
        val chapters = Regex("\"(/api/stream/[^\"]+/chapter/[^\"]+)\"").findAll(contract).map { it.groupValues[1] }.toSet()
        assertFalse(chapters.isEmpty())
        for (chapter in chapters) {
            assertEquals("https://films.example.test:8443$chapter", pictureAddress(chapter, server, 600, "webp"))
        }
    }

    @Test
    fun aTitleWithNoPictureHasNoAddress() {
        assertNull(pictureAddress(null, server))
    }

    @Test
    fun anythingButAPicturesPathOnThisServerIsRefused() {
        val version = "a".repeat(43)
        val refused = listOf(
            "",
            "https://other.example.test/api/stream/v1/pictures/id/$version",
            "//other.example.test/api/stream/v1/pictures/id/$version",
            "api/stream/v1/pictures/id/$version",
            "/api/v1/me",
            "/api/stream/v1/playbacks/$version/film.mp4",
            "/api/stream/v1/pictures/../$version",
            "/api/stream/v1/pictures/%2E%2E/$version",
            "/api/stream/v1/pictures/id/$version/../../../../v1/me",
            "/api/stream/v1/pictures\\id\\$version",
            "/api/stream/v1/pictures/id/$version?next=1",
            "/api/stream/v1/pictures/id/$version#part",
            "/api/stream/v1/pictures/id/$version\n",
            "/api/stream/v1/pictures/id/thumbnail/$version",
            "/api/stream/v1/pictures/id/wide/still/$version",
            "/api/stream/v1/pictures/id/wide/../$version",
            "/api/stream/v1/pictures/id/posters/$version",
            "/api/stream/v1/pictures/id/poster/wide/$version",
            "/api/stream/v1/pictures/id/poster/$version/more",
        )
        for (picture in refused) assertNull(picture, pictureAddress(picture, server))
    }

    @Test
    fun discreteWidthTiersAndFormatAppendToThreeSegmentV1Paths() {
        val poster = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/poster/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        val wide = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/wide/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        val still = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        assertEquals("https://films.example.test:8443$poster?w=300&format=webp", pictureAddress(poster, server, 300, "webp"))
        assertEquals("https://films.example.test:8443$still?w=600&format=webp", pictureAddress(still, server, 600, "webp"))
        assertEquals("https://films.example.test:8443$wide?w=1920&format=webp", pictureAddress(wide, server, 1920, "webp"))
    }

    @Test
    fun legacyTwoSegmentPathOmitsSizeAndFormatQueryParameters() {
        val legacy = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        assertEquals("https://films.example.test:8443$legacy", pictureAddress(legacy, server, 300, "webp"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedWidthTierIsRejected() {
        val poster = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/poster/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        pictureAddress(poster, server, 500, "webp")
    }

    @Test(expected = IllegalArgumentException::class)
    fun unsupportedFormatIsRejected() {
        val poster = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/poster/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
        pictureAddress(poster, server, 300, "avif")
    }
}
