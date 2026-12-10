package dev.octave.tv.harness

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay

// A test harness with synthetic rows, shaped like the plan's Home. Not a screen design.
class HarnessActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Harness() }
    }
}

private data object Home

private data class Details(val card: String)

@Composable
private fun Harness() {
    val backStack = remember { mutableStateListOf<Any>(Home) }
    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize().background(Color.Black),
        onBack = { backStack.removeAt(backStack.lastIndex) },
        entryProvider = { key ->
            when (key) {
                is Details -> NavEntry(key) { DetailsScreen(key.card) }
                // A second Select during the cross-fade must not push another detail screen.
                else -> NavEntry(key) {
                    HomeEntry(onOpen = { card -> if (backStack.last() == Home) backStack.add(Details(card)) })
                }
            }
        },
    )
}

// Saveable, so Back from a title finds the card it was opened from.
@Composable
private fun HomeEntry(onOpen: (String) -> Unit) {
    var opened by rememberSaveable { mutableStateOf(cardLabel(0, 0)) }
    HomeScreen(
        returnTo = opened,
        onOpen = {
            opened = it
            onOpen(it)
        },
    )
}
