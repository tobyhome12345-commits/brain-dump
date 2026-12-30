package app.braindump.core

import java.time.LocalDateTime

/**
 * One test for the AI: what is already saved, what gets dumped, and exactly what should be saved afterwards.
 *
 * Items are written `kind|text|day|time`:
 * - kind: T (to-do), I (idea), R (reminder)
 * - text: ` ~ ` separates wordings that are equally right
 * - day: how many days after [NOW], or `-` for none
 * - time: `17:00` when am/pm is certain, `6:30?` when it isn't, a part of the day like `night`, or `-`
 *
 * In [expect], `2=` means saved item 2 is untouched and `2>R|...` means it was changed to this.
 * A saved item that isn't listed must be gone. Anything else must be a new item.
 */
data class AiCase(
    val name: String,
    val group: String,
    val saved: List<String>,
    val dumps: List<String>,
    val expect: List<String>,
) {
    companion object {
        /** Every test happens at the same moment: Wednesday 13 January 2027, 10 in the morning. */
        val NOW: LocalDateTime = LocalDateTime.of(2027, 1, 13, 10, 0)
    }
}

/** The five that must always pass. The "Run AI tests" button runs these on the phone. */
val MUST_PASS = listOf(
    AiCase(
        "Dentist moved", "moving", emptyList(),
        listOf("Dentist 6:30 later today", "No dentist today, moved to tomorrow"),
        listOf("R|Dentist|1|6:30?"),
    ),
    AiCase(
        "Trash gets a time", "adding a time", emptyList(),
        listOf("Take out the trash", "Take out the trash at 5am"),
        listOf("R|Take out the trash|-|05:00"),
    ),
    AiCase(
        "Dentist cancelled", "cancelling", emptyList(),
        listOf("Dentist 6:30 today", "Dentist cancelled"),
        emptyList(),
    ),
    AiCase(
        "Two different things tomorrow", "similar items", emptyList(),
        listOf("Dentist tomorrow", "Bin night tomorrow"),
        listOf("R|Dentist|1|-", "R|Bin night|1|-"),
    ),
    AiCase(
        "Three things in one dump", "several at once", emptyList(),
        listOf("Feed the dog, clean my room, idea for a haunted lift game"),
        listOf("T|Feed the dog|-|-", "T|Clean my room|-|-", "I|Haunted lift game ~ Idea for a haunted lift game|-|-"),
    ),
)
