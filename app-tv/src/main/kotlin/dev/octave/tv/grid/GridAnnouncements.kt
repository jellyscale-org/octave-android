package dev.octave.tv.grid

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.octave.tv.R
import dev.octave.tv.library.Loaded
import dev.octave.tv.sharedWords

// What a screen reader says of the grid that isn't drawn as words of its own. It goes above everything else on the
// screen, as Android leaves out what is covered.
@Composable
internal fun GridAnnouncements(grid: GridState) {
    Column {
        NewCount(grid)
        LandedLetter(grid)
    }
}

// How many titles the filters leave: said with each answer, and only there to be read for the titles the grid opened
// with. A refusal has no count.
@Composable
private fun NewCount(grid: GridState) {
    val answers = grid.list.answers
    val openedWith = remember(grid) { answers }
    if (grid.list.titles !is Loaded.Ready) return
    key(answers) { Unseen(countWords(grid), isSaid = answers != openedWith) }
}

// The letter a hold or a media key landed on, and how many titles it has.
@Composable
private fun LandedLetter(grid: GridState) {
    val spoken = grid.letterHold.announcement ?: return
    val count = sharedWords(grid.collection.countWords, "count" to spoken.count)
    val words = stringResource(R.string.format_two_facts, spoken.letter.toString(), count)
    key(spoken.seq) { Unseen(words, isSaid = true) }
}

// Draws nothing, but has a size: Android is told nothing of a node without one. Each announcement needs a node of its
// own, as a screen reader may pass over a second change to the same one.
@Composable
private fun Unseen(words: String, isSaid: Boolean) {
    Spacer(
        Modifier
            .size(1.dp)
            .semantics {
                contentDescription = words
                if (isSaid) liveRegion = LiveRegionMode.Polite
            },
    )
}
