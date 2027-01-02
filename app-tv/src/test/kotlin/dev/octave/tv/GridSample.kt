package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridState
import dev.octave.tv.grid.TonightClock
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleList
import dev.octave.tv.sample.SampleTitle
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.TimeZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

// The sample Films and Shows as a viewer sees them sorted by title, with leading articles ignored. The tests keep
// their own copy: they share nothing with the app.
internal val FILMS_BY_TITLE = listOf(
    "Bumper Cars", "The Cartographer’s Daughter", "Copper Sky", "East of the Orchard", "The Glass Sea", "Glasshouse",
    "Grandad’s 80th", "Hum", "Ironwood", "Juniper Switchboard", "Kite Season at Orrin Bay", "Lantern Ferry",
    "The Long Quiet", "Low Tide at Marrow Bay", "Midnight Laundromat", "Moth and Meridian", "Neon Allotment",
    "Nine Winters North",
    "Orchard Under Glass", "Paper Lanterns", "Pebble Arithmetic", "Picnic Weather", "Quiet Ledger Street",
    "Rust Valley Lullaby",
    "Salt Road Postcards", "Seventh Tide", "Slate and Saffron", "Snow Day", "Sunday League", "Tape 7",
    "Tidewater Hymn", "The Tin Observatory",
    "The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards", "Under the Pylons",
    "Velvet Static", "A Weathervane for Ida",
    "Winter Allotment", "Yarrow Station", "潮見坂の郵便番号",
)

internal val SHOWS_BY_TITLE = listOf(
    "Atlas of Small Things", "Crumb", "Fieldwork", "Harbour Lights", "Ink and Estuary", "Kettle Hill Dispatch",
    "The Lamplighters’ Union", "Low Orbit Café", "Marrow Point", "Mill Pond Nocturne", "Night Bus to Calder End",
    "Orrery Lane",
    "Parcel Office Twelve", "Pip and the Paper Boats", "The Quarry Supper Club", "Rooftop Beekeepers of Elm Parade",
    "Saltmarsh Radio", "Signal Fires",
    "Sixpenny Observatory", "Thistle and Tram", "The Tideline Choir", "Umber Vale Surgery", "The Understudies",
    "Verdigris Row",
    "Wintering Hands", "A Year on Skerry Street", "Zinc Roof Diaries",
)

// Newest added first.
internal val FILMS_NEWEST = listOf(
    "The Long Quiet", "East of the Orchard", "Paper Lanterns", "Hum", "Copper Sky", "Midnight Laundromat",
)

// The films with a place, and the ones played to the end.
internal val FILMS_IN_PROGRESS = listOf("Glasshouse", "Nine Winters North", "Rust Valley Lullaby", "Velvet Static")
internal val FILMS_WATCHED = listOf("Ironwood", "Moth and Meridian", "Seventh Tide", "Slate and Saffron", "Tape 7")

internal const val LONG_FILM = "The Unabridged and Complete Account of the Winter the Harbour Clock Ran Backwards"
internal const val LAST_FILM = "潮見坂の郵便番号"

// A grid of these titles, at hand, for a test of the grid alone.
internal fun gridOf(collection: Collection, titles: List<SampleTitle>): GridState {
    val list = TitleList(
        CoroutineScope(Dispatchers.Unconfined),
        Dispatchers.Unconfined,
        atHand = true,
        askTitles = { Loaded.Ready(titles) },
        askGenres = { emptyList() },
    )
    return GridState(collection, list)
}

// From the grid's first row to Sort: Up to the line above it, which starts at Not watched yet, and Right.
internal fun AndroidComposeTestRule<*, MainActivity>.goToSort() {
    press(KEYCODE_DPAD_UP)
    press(KEYCODE_DPAD_RIGHT)
}

// 1080 px less the safe area's foot.
internal const val SAFE_FOOT = 1080 - 54

// The evening the Finish by tests are set in, on a TV in UTC that shows the 24-hour clock: 21:40, so the times
// offered are 22:30, 23:00, 23:30, 00:00 and 00:30.
internal val EVENING: Long = ZonedDateTime.of(2026, 12, 2, 21, 40, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

// A clock the test moves by hand.
internal class TestClock(var now: Long = EVENING)

private val deviceZone: TimeZone = TimeZone.getDefault()

internal fun AndroidComposeTestRule<*, MainActivity>.setTheEvening(): TestClock {
    val clock = TestClock()
    setTheZone("UTC")
    TonightClock.now = { clock.now }
    Settings.System.putString(activity.contentResolver, Settings.System.TIME_12_24, "24")
    return clock
}

internal fun setTheZone(zone: String) = TimeZone.setDefault(TimeZone.getTimeZone(zone))

// Half an hour before New York's clocks went back an hour in 2026: 00:20 on 1 November, daylight time.
internal val BEFORE_THE_CLOCKS_GO_BACK: Long =
    ZonedDateTime.of(2026, 11, 1, 4, 20, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

// The clock is the app's own again for the next test.
internal fun restoreTheClock() {
    TonightClock.now = System::currentTimeMillis
    TimeZone.setDefault(deviceZone)
}
