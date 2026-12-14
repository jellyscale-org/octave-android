package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp

private val FACT_NAME_GAP = 24.tvDp
private val FACT_ROW_GAP = 12.tvDp

// One fact: its name in secondary text, its value in primary.
internal data class Fact(val name: String, val value: String)

// The facts in two columns: each name, then its value level with it. At large text the value follows its name.
@Composable
internal fun Facts(facts: List<Fact>) {
    if (facts.isEmpty()) return
    val nameWidth = widestName(facts.map { it.name }, OctaveType.meta)
    Column(verticalArrangement = Arrangement.spacedBy(FACT_ROW_GAP)) {
        facts.forEach { fact ->
            if (isLargeText()) {
                Column(Modifier.drawnOnlyWhole()) {
                    OctaveText(fact.name, OctaveType.meta, color = OctaveColors.textSecondary)
                    OctaveText(fact.value, OctaveType.meta)
                }
                return@forEach
            }
            Row(Modifier.drawnOnlyWhole(), horizontalArrangement = Arrangement.spacedBy(FACT_NAME_GAP)) {
                OctaveText(fact.name, OctaveType.meta, Modifier.width(nameWidth), OctaveColors.textSecondary)
                OctaveText(fact.value, OctaveType.meta)
            }
        }
    }
}

@Composable
private fun widestName(names: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val widest = names.maxOfOrNull { measurer.measure(it, style).size.width } ?: 0
    return with(LocalDensity.current) { widest.toDp() }
}
