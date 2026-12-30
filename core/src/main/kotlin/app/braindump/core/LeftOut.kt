package app.braindump.core

/** Finds phrases of the ramble that none of the sorted items cover. */
object LeftOut {
    private val breaks = Regex("(?<!\\d)[.,;:!?]+|[.,;:!?]+(?!\\d)|\\n+|\\b(?:and|also|but|then)\\b", RegexOption.IGNORE_CASE)

    private val filler = (
        "um uh er ok okay so oh yeah yep lol haha hmm like just really kinda sorta maybe perhaps also and but then " +
            "what if i a an the to of for in on at my me it its is was be need gotta must should want wanna gonna have " +
            "remember forget dont remind idea wonder could would that this there anyway well right oops please pls you"
        ).split(" ").toSet()

    fun find(notes: String, items: List<String>): List<String> {
        val sorted = NoteWords(items.joinToString(" "))
        return notes.split(breaks)
            .map { it.trim() }
            .filter { phrase ->
                val content = NoteWords.tokens(phrase).filter { it !in filler }.distinct()
                val missing = content.count { sorted.notFrom(it).isNotEmpty() }
                content.isNotEmpty() && missing * 2 > content.size
            }
            .distinct()
    }
}
