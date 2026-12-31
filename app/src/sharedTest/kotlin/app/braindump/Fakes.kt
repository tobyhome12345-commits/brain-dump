package app.braindump

import android.net.Uri
import app.braindump.ai.PhoneAi
import app.braindump.core.AiRequest
import app.braindump.core.Filer
import app.braindump.core.TextSplitter
import app.braindump.data.Store
import app.braindump.model.DEFAULT_MODEL
import app.braindump.model.InstalledModel
import app.braindump.model.ModelState
import app.braindump.model.Models
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

/** Pretends to be the AI, with very simple rules. It's for testing the screens and saving, not the sorting. */
class FakeAi(private val store: Store) : PhoneAi {
    enum class Mood { GOOD, BROKEN, BROKEN_ONCE, MAKES_THINGS_UP, CRASHES, NEVER_FINISHES }

    var mood = Mood.GOOD
    var calls = 0
    var stopped = false
    var listCalls = 0
    var listsBroken = false

    override suspend fun prepare(model: InstalledModel) = store.update {
        it.copy(debug = it.debug.copy(backend = if (it.debug.useCpu) "CPU" else "GPU", loadMs = 4_200))
    }

    override suspend fun unload() = store.update { it.copy(debug = it.debug.copy(backend = null)) }

    override suspend fun generate(request: AiRequest, attempt: Int): String {
        if (request.system == Filer.SYSTEM) return makeLists(request.user)
        calls++
        val note = request.user.substringAfter("Note:\n").substringBefore("\n\nYour last reply")
        check(note.length <= TextSplitter.MAX_PART)
        val saved = Regex("(?m)^(\\d+)\\. (.+?)(?: \\(.*\\))?$").findAll(request.user.substringBefore("Note:")).map { it.groupValues[1] to it.groupValues[2] }.toList()
        return when (mood) {
            Mood.GOOD -> sort(note, saved)
            Mood.BROKEN -> "Sure! Here are your actions: {\"actions\":["
            Mood.BROKEN_ONCE -> if (attempt == 0) "{\"actions\":" else sort(note, saved)
            Mood.MAKES_THINGS_UP -> reply(listOf(add("Walk the elephant at 7:30")))
            Mood.CRASHES -> throw IllegalStateException("Fake engine failure")
            Mood.NEVER_FINISHES -> try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
    }

    private fun sort(note: String, saved: List<Pair<String, String>>): String {
        val about = saved.find { it.second.substringBefore(' ').lowercase() in note.lowercase() }
        if (about != null && "moved to" in note) {
            return reply(listOf("""{"says":"$note","do":"UPDATE","id":${about.first},"text":"${about.second}","when":"${note.substringAfter("moved to ")}"}"""))
        }
        if (about != null && "cancelled" in note) return reply(listOf("""{"says":"$note","do":"REMOVE","id":${about.first}}"""))
        return reply(
            note.split(Regex("[.,\n]")).map { it.trim().replace("\"", "") }.filter { it.isNotEmpty() && !it.startsWith("um") }.map { line ->
                val changed = saved.find { line.endsWith(" now") && it.second in line }
                if (changed == null) add(line) else """{"says":"$line","do":"UPDATE","id":${changed.first},"text":"${changed.second}","when":"$line"}"""
            },
        )
    }

    private fun makeLists(question: String): String {
        listCalls++
        if (listsBroken) return "{"
        if ("is not Family" in question) return """{"1":{"thing":"${question.substringAfter("New things:\n1. ").lines().first()}","list":"Visitors"}}"""
        return Regex("(?m)^(\\d+)\\. (.+)$").findAll(question.substringAfter("New things:")).joinToString(",", "{", "}") { match ->
            val (number, thing) = match.destructured
            val list = LISTS.entries.find { (words, _) -> Regex(words, RegexOption.IGNORE_CASE).containsMatchIn(thing) }?.value ?: "Bits and bobs"
            """"$number":{"thing":"$thing","list":"$list"}"""
        }
    }

    private fun add(line: String) = """{"says":"$line","do":"ADD","text":"$line","when":""}"""
    private fun reply(actions: List<String>) = """{"actions":[${actions.joinToString(",")}]}"""

    private companion object {
        val LISTS = mapOf(
            "dentist|optomatrist|vet" to "Health", "\\bbins?\\b|plate" to "Chores", "birthday" to "Birthdays", "homework|form" to "School",
            "\\bbuy\\b" to "Shopping", "comic|juggle|game" to "Making things", "swim|judo" to "Sport", "noodle|nan\\b" to "Family",
        )
    }
}

class FakeModels(start: ModelState = READY) : Models {
    override val state = MutableStateFlow(start)
    var downloads = 0

    override fun download() {
        downloads++
        state.value = ModelState.Downloading(312_000_000)
    }

    override fun stop() = state.update { ModelState.Missing((it as? ModelState.Downloading)?.bytes ?: 0) }
    override fun chooseFile(uri: Uri) { state.value = READY }
    override fun remove() { state.value = ModelState.Missing() }

    companion object {
        val READY = ModelState.Ready(InstalledModel(DEFAULT_MODEL.name, File("fake")))
    }
}
