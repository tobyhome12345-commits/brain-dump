package app.braindump.core

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** One thing the AI wants to do. [says] is the part of the note it comes from. */
sealed interface Action {
    val says: String

    data class Add(override val says: String, val text: String, val category: Category, val whenWords: String) : Action
    data class Update(override val says: String, val item: Item, val text: String, val whenWords: String) : Action
    data class Remove(override val says: String, val item: Item) : Action
}

/** Reads the AI's reply. Anything that isn't exactly the shape we asked for, or isn't from the note, is refused. */
object ReplyReader {
    fun read(reply: String, note: String, candidates: List<Item>): List<Action> {
        fun bad(problem: String): Nothing = throw BadReplyException(problem, reply)

        val json = try {
            Json.parseToJsonElement(unwrap(reply)) as? JsonObject ?: bad("it was not a JSON object")
        } catch (_: SerializationException) {
            bad("it was not valid JSON")
        }
        if (json.keys != setOf("actions")) bad("it must have exactly one list called actions")
        val list = json["actions"] as? JsonArray ?: bad("\"actions\" was not a list")
        if (list.isEmpty()) bad("the list of actions was empty")

        val noteWords = NoteWords(note)
        return list.map { element ->
            val fields = element as? JsonObject ?: bad("an action was not an object")
            fun text(key: String) = (fields[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: bad("\"$key\" was missing or not text")
            fun only(vararg keys: String) {
                if (fields.keys != keys.toSet()) bad("${text("do")} must have exactly: ${keys.joinToString(", ")}")
            }
            fun item() = (fields["id"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.let { candidates.getOrNull(it - 1) }
                ?: bad("\"id\" was not one of the saved numbers")
            fun honest(text: String, words: NoteWords) {
                val added = words.notFrom(text)
                if (added.isNotEmpty()) bad("it added words that are not in the note: ${added.joinToString(", ")}")
            }

            val says = text("says")
            if (says.none { it.isLetterOrDigit() }) bad("\"says\" was empty")
            honest(says, noteWords)
            when (text("do")) {
                "ADD" -> {
                    only("says", "do", "text", "list", "when")
                    val category = when (text("list")) {
                        "todo" -> Category.TODO
                        "idea" -> Category.IDEA
                        "reminder" -> Category.REMINDER
                        else -> bad("\"list\" must be todo, idea or reminder")
                    }
                    if (text("text").none { it.isLetterOrDigit() }) bad("an item had no text")
                    honest(text("text"), noteWords)
                    honest(text("when"), noteWords)
                    Action.Add(says, text("text"), category, text("when"))
                }
                "UPDATE" -> {
                    only("says", "do", "id", "text", "when")
                    val item = item()
                    honest(text("text"), NoteWords("$note ${item.text}"))
                    honest(text("when"), noteWords)
                    Action.Update(says, item, text("text"), text("when"))
                }
                "REMOVE" -> {
                    only("says", "do", "id")
                    Action.Remove(says, item())
                }
                else -> bad("\"do\" must be ADD, UPDATE or REMOVE")
            }
        }
    }

    /** Small models sometimes wrap JSON in a ``` fence or an empty think block. Nothing else is forgiven. */
    private fun unwrap(reply: String): String =
        reply.trim()
            .replace(Regex("^<think>\\s*</think>"), "").trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
}
