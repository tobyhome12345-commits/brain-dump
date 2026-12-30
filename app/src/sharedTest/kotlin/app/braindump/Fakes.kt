package app.braindump

import android.net.Uri
import app.braindump.ai.PhoneAi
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

/** Pretends to be the AI. It copies lines from the notes into lists using simple rules. */
class FakeAi(private val store: Store) : PhoneAi {
    enum class Mood { GOOD, BROKEN, BROKEN_ONCE, MAKES_THINGS_UP, CRASHES, NEVER_FINISHES }

    var mood = Mood.GOOD
    var calls = 0
    var stopped = false

    override suspend fun prepare(model: InstalledModel) = store.update {
        it.copy(debug = it.debug.copy(backend = if (it.debug.useCpu) "CPU" else "GPU", loadMs = 4_200))
    }

    override suspend fun unload() = store.update { it.copy(debug = it.debug.copy(backend = null)) }

    override suspend fun generate(userPrompt: String, attempt: Int): String {
        calls++
        val notes = userPrompt.substringAfter("Notes:\n").substringBefore("\n\nYour last reply")
        check(notes.length <= TextSplitter.MAX_PART)
        return when (mood) {
            Mood.GOOD -> sort(notes)
            Mood.BROKEN -> "Sure! Here are your lists: {\"todos\":["
            Mood.BROKEN_ONCE -> if (attempt == 0) "{\"todos\":" else sort(notes)
            Mood.MAKES_THINGS_UP -> """{"todos":["Walk the elephant at 7:30"],"ideas":[],"reminders":[]}"""
            Mood.CRASHES -> throw IllegalStateException("Fake engine failure")
            Mood.NEVER_FINISHES -> try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
    }

    private fun sort(notes: String): String {
        val lines = notes.split(Regex("[.,\n]")).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("um") }
        fun list(pick: (String) -> Boolean) = lines.filter(pick).joinToString(",") { "\"${it.replace("\"", "")}\"" }
        val idea = { line: String -> line.startsWith("what if") || line.startsWith("maybe") }
        val reminder = { line: String -> " is " in line }
        return """{"todos":[${list { !idea(it) && !reminder(it) }}],"ideas":[${list(idea)}],"reminders":[${list(reminder)}]}"""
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
