package app.braindump.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate
import java.util.UUID

@Serializable
enum class Category { TODO, IDEA, REMINDER }

object DateAsText : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

/** A time of day. When [sure] is false nobody said am or pm, and [hour] is 1 to 12 exactly as written. */
@Serializable
data class ClockTime(val hour: Int, val minute: Int, val sure: Boolean)

/** One saved thing. The first four fields are the ones version 1.0 wrote, so its files still load. */
@Serializable
data class Item(
    val category: Category,
    val text: String,
    val done: Boolean = false,
    val id: String = UUID.randomUUID().toString(),
    @Serializable(DateAsText::class) val date: LocalDate? = null,
    val time: ClockTime? = null,
    /** "morning", "afternoon", "evening" or "night", when that is all that was said. */
    val part: String? = null,
    /** "by", "before", "until", "after" or "around", so a deadline still reads like one. */
    val lead: String? = null,
    /** Which dump last touched this item. Bigger is newer; 0 means version 1.0. */
    val changedAt: Long = 0,
) {
    val hasWhen get() = date != null || time != null
}

enum class ChangeKind { ADDED, UPDATED, REMOVED, ALREADY_SAVED }

/** What one dump did to one item. */
data class Change(val kind: ChangeKind, val before: Item?, val after: Item?)

/** [skipped] holds bits of the dump the AI did nothing with, so they are never lost silently. */
data class DumpResult(val items: List<Item>, val changes: List<Change>, val skipped: List<String>)

/** Everything the model sees for one question, and the JSON shape its reply must have. */
data class AiRequest(val system: String, val examples: List<Pair<String, String>>, val user: String, val jsonSchema: String)

/** The only thing the rest of the app needs from an AI: text in, text out. */
interface TextAi {
    /**
     * Generates one reply. [attempt] is 0 for the first try and 1 for the retry.
     * Cancelling the calling coroutine must stop the generation.
     */
    suspend fun generate(request: AiRequest, attempt: Int): String
}

/** The AI replied, but the reply failed the checks. */
class BadReplyException(val problem: String, val reply: String) : Exception(problem)
