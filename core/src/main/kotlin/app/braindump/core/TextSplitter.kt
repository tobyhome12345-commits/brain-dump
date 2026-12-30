package app.braindump.core

/** Cuts a long ramble into parts small enough for the model, without dropping a character of meaning. */
object TextSplitter {
    const val MAX_PART = 900

    fun split(text: String, max: Int = MAX_PART): List<String> {
        val parts = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > max) {
            val cut = cutPoint(rest, max)
            parts += rest.substring(0, cut).trim()
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) parts += rest
        return parts.filter { it.isNotEmpty() }
    }

    /** Prefers a line break, then a sentence end, then a comma, then any space, in the second half. */
    private fun cutPoint(text: String, max: Int): Int {
        val half = max / 2
        val window = text.substring(0, max)
        for (marks in listOf("\n", ".!?", ",;", " ")) {
            val at = window.indexOfLast { it in marks }
            if (at >= half) return at + 1
        }
        // One giant "word": cut it, but never through the middle of an emoji.
        return if (text[max - 1].isHighSurrogate()) max - 1 else max
    }
}
