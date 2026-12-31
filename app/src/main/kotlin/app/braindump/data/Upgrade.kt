package app.braindump.data

import app.braindump.core.Item
import app.braindump.core.Matcher
import app.braindump.core.NoteWords
import app.braindump.core.WhenParser
import java.time.Instant
import java.time.ZoneId

/** Turns older versions' saved data into this version's, without losing anything. */
object Upgrade {
    /** 1: version 1.0. 2: version 1.1, which added real dates. 3: version 1.2, which added repeats and the AI's own lists. */
    const val VERSION = 3

    fun run(old: AppData, dayFirst: Boolean, zone: ZoneId = ZoneId.systemDefault(), nowMillis: Long = System.currentTimeMillis()): AppData {
        if (old.version >= VERSION) return old
        // Version 1.0 had a screen for checking items before saving. If it was open, those items are saved now.
        val review = old.review
        val data = if (review == null) old else old.copy(
            draft = if (old.draft == review.original) "" else old.draft,
            review = null,
            saved = old.saved + review.items.filter { it.text.isNotBlank() },
            originals = old.originals + Original(review.original, nowMillis),
        )
        return data.copy(version = VERSION, saved = data.saved.map { withRealDate(it, data.originals, dayFirst, zone) })
    }

    /**
     * "Dentist tomorrow" means the day after it was saved. Version 1.0 didn't write that day on each item, and version 1.1
     * didn't understand "every year", but they kept
     * every original dump with its time, so the day is known when all the item's words come from one of those.
     */
    private fun withRealDate(item: Item, originals: List<Original>, dayFirst: Boolean, zone: ZoneId): Item {
        if (item.done || item.hasWhen || Matcher.saysCancelled(item.text) || Matcher.saysChanged(item.text)) return item
        val readings = originals.filter { NoteWords(it.text).notFrom(item.text).isEmpty() }
            .map { WhenParser(Instant.ofEpochMilli(it.savedAt).atZone(zone).toLocalDateTime(), dayFirst).find(item.text) }
            .distinct()
        // No matching dump, or dumps from different days that disagree: the day is unknown, so leave it alone.
        val found = readings.singleOrNull() ?: return item
        if ((found.date == null && found.time == null && found.repeat == null) || Matcher.naming(found.rest).isEmpty()) return item
        return item.copy(
            text = found.rest.replaceFirstChar(Char::uppercase),
            date = found.date, time = found.time, end = found.end, part = found.part, lead = found.lead, repeat = found.repeat,
        )
    }
}
