package app.braindump.core

import java.time.LocalDateTime

/**
 * One test for the AI: what is already saved, what gets dumped, and exactly what should be saved afterwards.
 *
 * Items are written `kind|text|day|time`:
 * - kind: T, I or R. Left over from version 1.1, which had built-in To-dos, Ideas and Reminders lists. Not checked any more.
 * - text: ` ~ ` separates wordings that are equally right
 * - day: how many days after [NOW], or `-` for none. `*` adds a repeat: `2*fri`, `-*day`, `-*2week`, or `0*year/5` for 5 years
 * - time: `17:00` when am/pm is certain, `6:30?` when it isn't, `17:00-19:00` with an end, a part of the day like `night`, or `-`
 *
 * - a fifth part, on saved items only, is the list it is in
 *
 * [lists] checks the lists the AI made: things joined by `+` must share a list, things split by `;` must not,
 * `Buy cheese>Shopping` must go in that list, and `Buy cheese!Shopping` must be in any other list. Only things with `>` or `!` may leave
 * the list they were in.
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
    val lists: String = "",
) {
    companion object {
        /** Every test happens at the same moment: Wednesday 13 January 2027, 10 in the morning. */
        val NOW: LocalDateTime = LocalDateTime.of(2027, 1, 13, 10, 0)
    }
}

/** The ones that must always pass. The "Run AI tests" button runs these on the phone. */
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
    AiCase(
        "Birthday every year", "repeats", emptyList(),
        listOf("Every year on this day for the next 5 years is my birthdays"),
        listOf("R|My birthday ~ My birthdays|0*year/5|-"),
    ),
    AiCase(
        "Bins twice and the bin truck", "two days", listOf("R|Dentist|1|20:00", "R|Optomatrist|1|20:00"),
        listOf("Optomatrist is in 5 days at 6pm now. I should take out the bins tomorrow and tonight but the bin truck comes in 3 days at 6am"),
        listOf("1=", "2>R|Optomatrist|5|18:00", "R|Take out the bins|1|-", "R|Take out the bins|0|night", "R|Bin truck comes ~ Bin truck|3|06:00"),
    ),
    AiCase(
        "A job for something later", "two things", listOf("R|Dentist|1|20:00"),
        listOf("I should research about the plants today for my project in 3 weeks."),
        listOf("1=", "R|Research plants ~ Research about the plants|0|-", "R|Project due|21|-"),
    ),
    AiCase(
        "A move and two more things", "two things", listOf("R|Dentist|1|20:00", "R|Optomatrist|5|18:00", "R|Buy milk|-|-"),
        listOf("Wait no dentist tomorrow, its now 1 week from now 4pm. Soccer tryouts tomorrow at 2am. I should research about the plants today for my project in 3 weeks."),
        listOf("1>R|Dentist|7|16:00", "2=", "3=", "R|Soccer tryouts|1|02:00", "R|Research plants ~ Research about the plants|0|-", "R|Project due|21|-"),
    ),
    AiCase(
        "From one time to another", "start and end", listOf("R|Dentist|7|16:00"),
        listOf("Soccer tryouts tomorrow at 2am. I want to learn a new skill tomorrow 5am to 10am."),
        listOf("1=", "R|Soccer tryouts|1|02:00", "R|Learn a new skill ~ Learn new skill|1|05:00-10:00"),
    ),
    AiCase(
        "The AI makes its own lists", "lists",
        listOf("R|Dentist|1|20:00", "R|Optomatrist|5|18:00", "R|Take out the bins|0|night", "R|Bin truck comes|3|06:00", "R|My birthday|0*year/5|-"),
        emptyList(), listOf("1=", "2=", "3=", "4=", "5="),
        lists = "Dentist + Optomatrist ; Take out the bins + Bin truck comes ; My birthday",
    ),
    AiCase(
        "Not in that list", "changing lists",
        listOf("R|Dinner with Nan|3|-|Family", "R|Captain Noodle visits my house|1|17:00|Family", "T|Buy milk|-|-|Shopping"),
        listOf("Captain Noodle isnt my family"), listOf("1=", "2=", "3="),
        lists = "Captain Noodle visits my house!Family",
    ),
)
