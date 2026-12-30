package app.braindump.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Decides whether an AI reply can be trusted. Two checks:
 * 1. Shape: exactly the JSON we asked for.
 * 2. Honesty: every item is made of words from the person's own notes.
 */
object ReplyChecker {
    private val lists = linkedMapOf(
        "todos" to Category.TODO,
        "ideas" to Category.IDEA,
        "reminders" to Category.REMINDER,
    )

    fun check(reply: String, notes: String): List<SortedItem> {
        fun bad(problem: String): Nothing = throw BadReplyException(problem, reply)

        val json = try {
            Json.parseToJsonElement(unwrap(reply)) as? JsonObject ?: bad("it was not a JSON object")
        } catch (_: SerializationException) {
            bad("it was not valid JSON")
        }
        if (json.keys != lists.keys) bad("it must have exactly the lists todos, ideas and reminders")

        val items = lists.flatMap { (key, category) ->
            val array = json[key] as? JsonArray ?: bad("\"$key\" was not a list")
            array.map { element ->
                val text = (element as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
                    ?: bad("\"$key\" had something that was not text")
                if (text.none { it.isLetterOrDigit() }) bad("\"$key\" had an empty item")
                SortedItem(category, text.replaceFirstChar { it.uppercase() })
            }
        }
        if (items.isEmpty()) bad("every list was empty")

        val words = NoteWords(notes)
        for (item in items) {
            val added = words.notFrom(item.text)
            if (added.isNotEmpty()) bad("it added words that are not in the notes: ${added.joinToString(", ")}")
        }
        return items
    }

    /** Small models sometimes wrap JSON in a ``` fence or an empty think block. Nothing else is forgiven. */
    private fun unwrap(reply: String): String =
        reply.trim()
            .replace(Regex("^<think>\\s*</think>"), "").trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
}
