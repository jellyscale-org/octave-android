package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.graphics.Rect
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.TitleData
import dev.octave.tv.library.readyValue
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import kotlinx.coroutines.CompletableDeferred

// The sample, but Saltmarsh Radio has run for `seasonCount` seasons, each past the third a copy of its second, whose
// episodes have stills. One wide picture stands behind every title and waits on `wideGate`: `backdrop`, or black but for
// a white part, `bright`, where that is set. Continue watching has the show in `resumesIn`, where that is set.
internal open class ManySeasonsApp : Application(), LibraryOwner {
    var seasonCount = 15
    protected open val resumesIn: Int? = null
    var backdrop = "b-saltmarsh.webp"
    var bright: Rect? = null
    var wideGate = CompletableDeferred(Unit)

    override val library: Library = object : Library by SampleLibrary {
        override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(listOfNotNull(resumesIn?.let(::placeIn)))

        override fun title(id: String): Loaded<TitleData> {
            val title = SampleLibrary.title(id)
            val page = (title.readyValue() as? TitleData.Show)?.page
            if (page == null || id != LONG_SHOW) return title
            val more = (page.seasons.size + 1..seasonCount).map { page.seasons[1].copy(number = it) }
            return Loaded.Ready(TitleData.Show(page.copy(seasons = page.seasons + more)))
        }

        override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
            private val art = AssetPictures(assets)

            override val server get() = "many-seasons-$backdrop-$bright"

            override suspend fun fetch(name: String): Fetched {
                if (!name.startsWith("b-")) return art.fetch(name)
                wideGate.await()
                return bright?.let { Fetched.Bytes(blackBut(it)) } ?: art.fetch(backdrop)
            }
        }
    }

    private fun placeIn(season: Int) = SampleCard(
        LONG_SHOW,
        SampleKind.Show(seasonCount),
        note = null,
        progress = SampleProgress(0.6f, 22),
        firstEpisode = SampleFirstEpisode(season, 4, 54, id = null, name = "The Night Ferry"),
    )
}

// The same, resumed in its twelfth season.
internal class LateSeasonApp : ManySeasonsApp() {
    override val resumesIn = 12
}

private const val LONG_SHOW = "Saltmarsh Radio"
