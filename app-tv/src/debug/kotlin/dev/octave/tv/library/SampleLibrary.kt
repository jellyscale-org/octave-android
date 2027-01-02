package dev.octave.tv.library

import android.content.res.AssetManager
import dev.octave.contract.Action
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleGridData
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.sample.SampleTitlePages

// The invented titles every screen was built on, in the debug build only. A sample title's id is its name.
internal object SampleLibrary : Library {
    override val atHand = true

    override val plays = Plays.TestFilm

    override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(SampleHomeData.rows)

    // The sample's titles carry no genres, so there is none to narrow them by.
    override fun films(filters: ListFilters): Loaded<List<SampleTitle>> =
        Loaded.Ready(SampleGridData.films.filterNot { filters.notWatched && it.watched })

    override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> =
        Loaded.Ready(SampleGridData.shows.filterNot { filters.notWatched && it.watched })

    override fun title(id: String): Loaded<TitleData> {
        SampleTitlePages.film(id)?.let { return Loaded.Ready(TitleData.Film(it)) }
        val show = SampleTitlePages.show(id) ?: return Loaded.Problem(TITLE_NOT_FOUND, Action.RELOAD)
        return Loaded.Ready(TitleData.Show(show))
    }

    // The sample's films, then its shows, whose name holds the query; one page.
    override fun search(query: String, from: String?): Loaded<SearchPage> {
        val found = (SampleGridData.films + SampleGridData.shows).filter { it.title.contains(query, ignoreCase = true) }
        return Loaded.Ready(SearchPage(found, next = null))
    }

    override fun pictures(assets: AssetManager): PictureSource = AssetPictures(assets)
}
