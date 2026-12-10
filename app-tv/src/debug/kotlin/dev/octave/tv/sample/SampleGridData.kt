package dev.octave.tv.sample

// All of Films' and Shows' invented content. Only the debug build has it. A title on Home has the same facts here.

private fun poster(name: String) = "p-$name.webp"

private fun wide(name: String) = "b-$name.webp"

// A title's note is Home's where Home has the title, so the plate and its page never disagree.
private fun SampleTitle.withHomeNote(): SampleTitle = when (this) {
    is SampleTitle.Film -> copy(note = homeCard(title)?.note ?: note)
    is SampleTitle.Show -> copy(note = homeCard(title)?.note ?: note)
}

private fun film(title: String, year: Int, minutes: Int, poster: String? = null, wide: String? = null) =
    SampleTitle.Film(title, year, minutes, poster?.let(::poster), wide = wide?.let(::wide))

private fun watchedFilm(title: String, year: Int, minutes: Int, poster: String? = null, wide: String? = null) =
    SampleTitle.Film(title, year, minutes, poster?.let(::poster), watched = true, wide = wide?.let(::wide))

private fun startedFilm(
    title: String,
    year: Int,
    minutes: Int,
    place: SampleProgress,
    poster: String? = null,
    wide: String? = null,
) = SampleTitle.Film(title, year, minutes, poster?.let(::poster), place = place, wide = wide?.let(::wide))

// Each list is newest added first, as jellyscale's date-added order gives it. By title, Films ends in a short row of
// three, six across; Shows in a short row of three, six across, or a lone card, two across.
object SampleGridData {
    val films: List<SampleTitle> = listOf(
        film("The Long Quiet", 2022, 117, "long-quiet", wide = "long-quiet"),
        film("East of the Orchard", 2020, 124, "east-orchard", wide = "east-orchard"),
        film("Paper Lanterns", 2019, 112, "paper-lanterns"),
        film("Hum", 2024, 88, "hum"),
        film("Copper Sky", 2018, 109, "copper-sky", wide = "copper-sky"),
        film("Midnight Laundromat", 2021, 94, "laundromat"),
        film("Low Tide at Marrow Bay", 2023, 101, "marrow-bay", wide = "marrow-bay"),
        film("The Cartographer’s Daughter", 2016, 131, "cartographer"),
        watchedFilm("Ironwood", 2017, 122, "ironwood"),
        watchedFilm("Tape 7", 1993, 86, "tape7"),
        film("Snow Day", 2022, 84, "snow-day", wide = "snow-day"),
        film("The Glass Sea", 2020, 126),
        film("Picnic Weather", 2025, 92, "picnic"),
        film("Bumper Cars", 2024, 81, "bumper"),
        film("Sunday League", 2023, 98, "sunday-league"),
        film("Grandad’s 80th", 2019, 47),
        startedFilm("Glasshouse", 2024, 103, SampleProgress(0.5f, 51), "glasshouse"),
        startedFilm("Nine Winters North", 2021, 148, SampleProgress(0.51f, 72), "nine-winters"),
        startedFilm("Velvet Static", 1987, 96, SampleProgress(0.4f, 58), "velvet-static"),
        film("Winter Allotment", 2025, 111),
        film("潮見坂の郵便番号", 2022, 119),
        film("Juniper Switchboard", 2023, 107),
        startedFilm("Rust Valley Lullaby", 2018, 118, SampleProgress(0.4f, 71)),
        film("The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards", 2013, 142),
        film("Under the Pylons", 2019, 105),
        film("Kite Season at Orrin Bay", 2018, 93),
        film("Orchard Under Glass", 2016, 102),
        film("Tidewater Hymn", 2020, 89),
        film("Lantern Ferry", 2010, 99),
        film("Neon Allotment", 2024, 104),
        watchedFilm("Slate and Saffron", 2020, 96),
        watchedFilm("Seventh Tide", 2013, 110),
        film("Pebble Arithmetic", 2025, 115),
        film("Quiet Ledger Street", 2012, 128),
        film("Salt Road Postcards", 2022, 100),
        film("The Tin Observatory", 2023, 121),
        watchedFilm("Moth and Meridian", 2014, 133),
        film("A Weathervane for Ida", 2015, 97),
        film("Yarrow Station", 2011, 99),
    ).map { it.withHomeNote() }

    val shows: List<SampleTitle> = listOf(
        SampleTitle.Show("The Understudies", 2, 44, poster("understudies")),
        SampleTitle.Show("Atlas of Small Things", 1, 28, poster("atlas")),
        SampleTitle.Show("Fieldwork", 3, 48, poster("fieldwork"), partWay = true),
        SampleTitle.Show("Pip and the Paper Boats", 2, 11, poster("pip")),
        SampleTitle.Show("Crumb", 1, 24, poster("crumb"), watched = true),
        SampleTitle.Show(
            "Saltmarsh Radio", 3, 54, poster("saltmarsh"), newEpisode = true, place = SampleProgress(0.6f, 22),
            wide = wide("saltmarsh"),
        ),
        SampleTitle.Show("Signal Fires", 1, 46, poster("signal-fires"), place = SampleProgress(0.1f, 40), wide = wide("signal-fires")),
        SampleTitle.Show("Harbour Lights", 2, 58, poster("harbour-lights"), place = SampleProgress(0.8f, 12), wide = wide("harbour-lights")),
        SampleTitle.Show("Low Orbit Café", 2, 26, newEpisode = true),
        SampleTitle.Show("Kettle Hill Dispatch", 1, 51, newEpisode = true),
        SampleTitle.Show("Verdigris Row", 2, 45),
        SampleTitle.Show("Night Bus to Calder End", 2, 38),
        SampleTitle.Show("Thistle and Tram", 5, 29),
        SampleTitle.Show("Orrery Lane", 7, 47),
        SampleTitle.Show("Ink and Estuary", 1, 44),
        SampleTitle.Show("Rooftop Beekeepers of Elm Parade", 3, 31),
        SampleTitle.Show("Umber Vale Surgery", 8, 43),
        SampleTitle.Show("The Lamplighters’ Union", 3, 50),
        SampleTitle.Show("Zinc Roof Diaries", 1, 22),
        SampleTitle.Show("Sixpenny Observatory", 1, 36),
        SampleTitle.Show("The Quarry Supper Club", 2, 23),
        SampleTitle.Show("Parcel Office Twelve", 1, 49),
        SampleTitle.Show("The Tideline Choir", 1, 57),
        SampleTitle.Show("A Year on Skerry Street", 3, 52),
        SampleTitle.Show("Mill Pond Nocturne", 4, 42),
        SampleTitle.Show("Marrow Point", 1, 55, watched = true),
        SampleTitle.Show("Wintering Hands", 1, 41, watched = true),
    ).map { it.withHomeNote() }
}
