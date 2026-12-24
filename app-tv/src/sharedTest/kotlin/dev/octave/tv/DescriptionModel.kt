package dev.octave.tv

// More at the end of a page's description, where its two lines cut it, else nowhere to go: Select opens the whole
// description and More becomes Less, which closes it, as Back does there. Written from the intended behavior. Sizes
// are in dp.
internal class DescriptionModel(val cut: Boolean) {
    var open = false
        private set

    val expected: Expected
        get() {
            if (open) return Expected.Control("Show less of the description", LESS_WIDTH, WORD_HEIGHT)
            return Expected.Control("Read the whole description", MORE_WIDTH, WORD_HEIGHT)
        }

    fun toggle() {
        open = !open
    }

    fun close() {
        open = false
    }

    private companion object {
        const val MORE_WIDTH = 45
        const val LESS_WIDTH = 41
        const val WORD_HEIGHT = 14
    }
}
