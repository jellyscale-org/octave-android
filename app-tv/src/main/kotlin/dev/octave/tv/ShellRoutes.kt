package dev.octave.tv

// How a caller outside the app shell opens one of its screens. The shell fills each in as it is drawn; until then
// each does nothing.
internal class ShellRoutes {
    // Search, in place of the screen, with focus on its keyboard.
    var openSearch: () -> Unit = {}
        internal set
}
