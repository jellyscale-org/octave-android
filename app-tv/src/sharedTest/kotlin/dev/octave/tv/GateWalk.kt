package dev.octave.tv

// Single taps each seed presses at random once the scripted tour has been walked. Held keys and bursts are extra.
internal const val RANDOM_TAPS = 100

// The scripted tour whole, then random steps until RANDOM_TAPS of them have been single taps. A random step is asked
// for only once the step before it has been taken, as it depends on where that one left the app.
internal fun gateSteps(tour: List<Step>, randomStep: () -> Step): Sequence<Step> = sequence {
    yieldAll(tour)
    var taps = 0
    while (taps < RANDOM_TAPS) {
        val step = randomStep()
        yield(step)
        if (step is Step.Tap) taps++
    }
}

// A seed's walk counts only when it took the whole tour and then its random taps.
internal fun requireWholeWalk(tour: List<Step>, walked: List<Step>) {
    val scripted = walked.take(tour.size)
    check(scripted == tour) { "the scripted walk was cut short: ${scripted.size} of ${tour.size} steps" }
    val random = walked.drop(tour.size).count { it is Step.Tap }
    check(random >= RANDOM_TAPS) { "the scripted walk was followed by $random of $RANDOM_TAPS random taps" }
}

// The short gate walks once and ends three times: each ending its random taps, no two pressing the same steps.
internal fun requireThreeEndings(endings: List<List<Step>>) {
    check(endings.size == 3) { "${endings.size} of 3 endings ran" }
    endings.forEach { ending ->
        val taps = ending.count { it is Step.Tap }
        check(taps >= RANDOM_TAPS) { "an ending had $taps of $RANDOM_TAPS random taps" }
    }
    check(endings.toSet().size == endings.size) { "two endings pressed the same steps" }
}
