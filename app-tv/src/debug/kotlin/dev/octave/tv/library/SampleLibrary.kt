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

    override val accountInitial = SampleHomeData.ACCOUNT_INITIAL

    override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(SampleHomeData.rows)

    override fun films(): Loaded<List<SampleTitle>> = Loaded.Ready(SampleGridData.films)

    override fun shows(): Loaded<List<SampleTitle>> = Loaded.Ready(SampleGridData.shows)

    override fun title(id: String): Loaded<TitleData> {
        SampleTitlePages.film(id)?.let { return Loaded.Ready(TitleData.Film(it)) }
        val show = SampleTitlePages.show(id) ?: return Loaded.Problem(TITLE_NOT_FOUND, Action.RELOAD)
        return Loaded.Ready(TitleData.Show(show))
    }

    override fun pictures(assets: AssetManager): PictureSource = AssetPictures(assets)
}
