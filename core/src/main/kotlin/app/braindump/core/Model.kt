package app.braindump.core

import kotlinx.serialization.Serializable

@Serializable
enum class Category { TODO, IDEA, REMINDER }

/** One line the AI pulled out of a ramble. */
data class SortedItem(val category: Category, val text: String)

/** [leftOut] holds bits of the ramble that the AI did not put in any list, so they are never lost silently. */
data class SortResult(val items: List<SortedItem>, val leftOut: List<String>)

/** The only thing the rest of the app needs from an AI: text in, text out. */
interface TextAi {
    /**
     * Generates one reply using the prompt and examples in [Prompt]. [attempt] is 0 for the first try and 1 for the retry.
     * Cancelling the calling coroutine must stop the generation.
     */
    suspend fun generate(userPrompt: String, attempt: Int): String
}

/** The AI replied, but the reply failed the checks in [ReplyChecker]. */
class BadReplyException(val problem: String, val reply: String) : Exception(problem)
