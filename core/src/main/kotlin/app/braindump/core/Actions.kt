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
    val savedItem: Item? get() = null

    /** This action, no longer quoting [extras], which turned out to be about something else. */
    fun without(extras: List<String>): Action {
        fun cut(text: String) = extras.fold(text) { left, extra -> left.replace(extra, "") }.trim(' ', ',', '.', ';')
            .removeSuffix(" and").removeSuffix(" also").trim(' ', ',')
        return when (this) {
            is Add -> this
            is Update -> copy(says = cut(says), whenWords = cut(whenWords))
            is Remove -> copy(says = cut(says))
        }
    }

    data class Add(override val says: String, val text: String, val whenWords: String, val known: FoundWhen? = null) : Action
    data class Update(override val says: String, val item: Item, val text: String, val whenWords: String) : Action {
        override val savedItem get() = item
    }
    data class Remove(override val says: String, val item: Item) : Action {
        override val savedItem get() = item
    }
}

/**
 * Reads the AI's reply. Anything that isn't exactly the shape we asked for is refused.
 * Small models like to go through the saved things as well. Those actions don't quote the note, so they are ignored.
 */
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
        val actions = list.mapNotNull { element ->
            val fields = element as? JsonObject ?: bad("an action was not an object")
            fun text(key: String) = (fields[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim() ?: bad("\"$key\" was missing or not text")
            fun only(vararg keys: String) {
                if (fields.keys != keys.toSet()) bad("${text("do")} must have exactly: ${keys.joinToString(", ")}")
            }
            fun item() = (fields["id"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.let { candidates.getOrNull(it - 1) }
                ?: bad("\"id\" was not one of the saved numbers")
            /** Made-up words are thrown away. The caller then falls back to the person's own words. */
            fun honest(text: String, words: NoteWords) = if (words.notFrom(text).isEmpty()) text else ""

            val says = text("says")
            if (says.none { it.isLetterOrDigit() }) bad("\"says\" was empty")
            val quoted = noteWords.notFrom(says).isEmpty()
            val action = when (text("do")) {
                "ADD" -> {
                    only("says", "do", "text", "when")
                    if (text("text").none { it.isLetterOrDigit() }) bad("an item had no text")
                    Action.Add(says, honest(text("text"), NoteWords(says)), honest(text("when"), noteWords))
                }
                "UPDATE" -> {
                    only("says", "do", "id", "text", "when")
                    val item = item()
                    Action.Update(says, item, honest(text("text"), NoteWords("$says ${item.text}")), honest(text("when"), noteWords))
                }
                "REMOVE" -> {
                    only("says", "do", "id")
                    Action.Remove(says, item())
                }
                else -> bad("\"do\" must be ADD, UPDATE or REMOVE")
            }
            action.takeIf { quoted }
        }.distinct()
        if (actions.isEmpty()) bad("\"says\" must be copied from the note")
        return joined(actions)
    }

    /** "Can't do Monday" and "it's Friday now" are one thought. If the AI split it in two, put it back together. */
    private fun joined(actions: List<Action>): List<Action> = buildList {
        for (next in actions) {
            val last = lastOrNull()
            // "No dentist tomorrow" then "its now Friday 4pm": the second names nothing, so it's about the one before it.
            if (last != null && next !is Action.Remove && Matcher.naming(next.says).isEmpty() && (next.savedItem == null || last.savedItem?.id != next.savedItem?.id)) {
                removeAt(lastIndex)
                val says = "${last.says}, ${next.says}"
                val item = last.savedItem
                add(if (item == null) Action.Add(says, (last as Action.Add).text, "") else Action.Update(says, item, "", ""))
                continue
            }
            val sameItem = last != null && last.savedItem != null && last.savedItem?.id == next.savedItem?.id
            if (!sameItem || (last is Action.Remove && next is Action.Remove)) {
                add(next)
                continue
            }
            removeAt(lastIndex)
            val says = when {
                next.says in last.says -> last.says
                last.says in next.says -> next.says
                else -> "${last.says}, ${next.says}"
            }
            val updates = listOf(last, next).filterIsInstance<Action.Update>()
            add(Action.Update(says, next.savedItem!!, updates.last().text, updates.joinToString(" ") { it.whenWords }.trim()))
        }
    }

    /** Small models sometimes wrap JSON in a ``` fence or an empty think block. Nothing else is forgiven. */
    internal fun unwrap(reply: String): String =
        reply.trim()
            .replace(Regex("^<think>\\s*</think>"), "").trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
}
