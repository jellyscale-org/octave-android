package dev.octave.tv.sample

import dev.octave.design.R as SharedR

// All of Home's invented content, in one place. Only the debug build has it.

private fun film(title: String, year: Int, minutes: Int, note: String, art: SampleArt) =
    SampleCard(title, SampleKind.Film(year, minutes), note, art = art)

private fun show(title: String, seasons: Int, note: String, art: SampleArt) =
    SampleCard(title, SampleKind.Show(seasons), note, art = art)

private fun both(name: String) = SampleArt(wide = "b-$name.webp", poster = "p-$name.webp")

private fun posterOnly(name: String) = SampleArt(poster = "p-$name.webp")

private fun wideOnly(name: String) = SampleArt(wide = "b-$name.webp")

// A show part-way through an episode: the show's card, carrying the episode Resume plays.
private fun showAt(title: String, seasons: Int, episode: SampleFirstEpisode, note: String, place: SampleProgress, art: SampleArt) =
    SampleCard(title, SampleKind.Show(seasons), note, place, art, firstEpisode = episode)

// Continue watching, newest first: each card with the viewer's place. Velvet Static's length isn't known, so it shows
// no place line and Resume says no time left. Signal Fires' episode is at its very start, so it has no place and plays.
private val continueWatching = listOf(
    showAt(
        "Saltmarsh Radio", 3,
        SampleFirstEpisode(2, 4, 54, id = null, name = "The Night Ferry"),
        "A late-night presenter on a coastal station keeps a cut-off village company through the worst storm in " +
            "a century, and starts receiving calls from someone who should not be alive.",
        SampleProgress(0.6f, 22),
        wideOnly("saltmarsh"),
    ),
    SampleCard(
        "Nine Winters North",
        SampleKind.Film(2021, 148),
        "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind over a single " +
            "impossible winter. Told in letters she never sends.",
        SampleProgress(0.51f, 72),
        wideOnly("nine-winters"),
    ),
    SampleCard(
        "Glasshouse",
        SampleKind.Film(2024, 103),
        "An architect moves into the house she designed for a client who vanished before it was finished.",
        SampleProgress(0.5f, 51),
        wideOnly("glasshouse"),
    ),
    SampleCard(
        "Velvet Static",
        SampleKind.Film(1987, 96),
        "A night-shift cab driver picks up a fare who knows the route home a little too well.",
        SampleProgress(watched = null, minutesLeft = null),
        wideOnly("velvet-static"),
    ),
    showAt(
        "Harbour Lights", 2,
        SampleFirstEpisode(1, 3, 48, id = null, name = "Slack Water"),
        "Two detectives who cannot stand each other work the night docks of a port city that never quite sleeps.",
        SampleProgress(0.8f, 12),
        wideOnly("harbour-lights"),
    ),
    showAt(
        "Signal Fires", 1,
        SampleFirstEpisode(1, 6, 45, id = null, name = "The Last Beacon"),
        "When every network on the island goes dark, a schoolteacher relights the old beacon chain to find out who " +
            "is still out there.",
        SampleProgress(watched = null, minutesLeft = 45, started = false),
        wideOnly("signal-fires"),
    ),
)

private val recentlyAdded = listOf(
    film(
        "The Long Quiet", 2022, 117,
        "The last keeper of a decommissioned lighthouse refuses to leave, and the fog refuses to lift.",
        both("long-quiet"),
    ),
    film(
        "East of the Orchard", 2020, 124,
        "Three generations, one failing apple farm and the summer they finally decide whether to sell.",
        both("east-orchard"),
    ),
    film(
        "Paper Lanterns", 2019, 112,
        "Two strangers meet on a bridge during the river festival and agree to meet again in exactly one year.",
        posterOnly("paper-lanterns"),
    ),
    film(
        "Hum", 2024, 88,
        "The night operator of a radio telescope hears a tone that is only ever there when she is alone.",
        posterOnly("hum"),
    ),
    film(
        "Copper Sky", 2018, 109,
        "A retired rodeo rider drives four hundred miles of desert road to return a horse that was never hers.",
        both("copper-sky"),
    ),
    film(
        "Midnight Laundromat", 2021, 94,
        "Every Thursday at 3 a.m., the same two insomniacs. Neither is there for the laundry.",
        posterOnly("laundromat"),
    ),
    film(
        "Low Tide at Marrow Bay", 2023, 101,
        "A boat that sank forty years ago surfaces on the mudflats overnight, and the village would rather it hadn't.",
        both("marrow-bay"),
    ),
    film(
        "The Cartographer’s Daughter", 2016, 131,
        "Below deck on a ship bound for a coast no map agrees on, a mapmaker's daughter finishes the chart her " +
            "father could not.",
        posterOnly("cartographer"),
    ),
    show(
        "The Understudies", 2,
        "Behind a long-running musical, the people who know every line and never get to say them.",
        posterOnly("understudies"),
    ),
    show(
        "Atlas of Small Things", 1,
        "Six episodes, each spent in a single square metre of ground: a hedge, a pond, a roof, a crack in a pavement.",
        posterOnly("atlas"),
    ),
    film(
        "Ironwood", 2017, 122,
        "A deserter and a cartographer's mule cross a forest that both armies swear is empty.",
        posterOnly("ironwood"),
    ),
    show(
        "Fieldwork", 3,
        "Three archaeologists, one trench, no funding and a find that might be nothing at all.",
        posterOnly("fieldwork"),
    ),
    show(
        "Pip and the Paper Boats", 2,
        "A small fox folds a new paper boat every morning and follows it wherever the stream goes.",
        posterOnly("pip"),
    ),
    show(
        "Crumb", 1,
        "One baker, one loaf an episode, and the slow, flour-covered hours it takes.",
        posterOnly("crumb"),
    ),
    film(
        "Tape 7", 1993, 86,
        "A video shop clerk finds a tape that isn't on any list.",
        posterOnly("tape7"),
    ),
    film(
        "Snow Day", 2022, 84,
        "School is closed, the hill is open, and a nine-year-old has exactly one day to win back her best friend.",
        both("snow-day"),
    ),
    // No picture at all: a type card.
    film(
        "The Glass Sea", 2020, 126,
        "A diver maps a wreck that is never in the same place twice.",
        SampleArt(),
    ),
)

object SampleHomeData {
    val rows: List<SampleRow> = listOf(SampleRow(SharedR.string.heading_recently_added, wide = false, cards = recentlyAdded))

    // What the sample viewer can carry on with, newest first.
    val continuing: List<SampleCard> = continueWatching

    // Every card a title's page may take its note and pictures from.
    val cards: List<SampleCard> = continueWatching + recentlyAdded
}
