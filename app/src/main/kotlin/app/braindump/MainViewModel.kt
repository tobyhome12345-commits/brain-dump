package app.braindump

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.braindump.ai.describe
import app.braindump.core.BadReplyException
import app.braindump.core.AiCaseResult
import app.braindump.core.AiCaseRunner
import app.braindump.core.Change
import app.braindump.core.ChangeKind
import app.braindump.core.ClockTime
import app.braindump.core.Filer
import app.braindump.core.Item
import app.braindump.core.ListTalk
import app.braindump.core.MUST_PASS
import app.braindump.core.Reminders
import app.braindump.core.Sorter
import app.braindump.core.WhenText
import app.braindump.core.sure
import app.braindump.core.ticked
import app.braindump.data.AppData
import app.braindump.data.Backup
import app.braindump.data.BackupFile
import app.braindump.data.BadBackupException
import app.braindump.data.Original
import app.braindump.model.InstalledModel
import app.braindump.model.ModelState
import app.braindump.remind.Check
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

sealed interface Work {
    data object Idle : Work
    data object LoadingAi : Work
    data class Sorting(val part: Int, val total: Int) : Work
    data class Problem(val message: String) : Work
}

/** What the last dump changed, shown under the text box. */
data class LastDump(val changes: List<Change>, val skipped: List<String>)

/** Everything needed to put things back exactly as they were before a dump. */
data class Undo(val saved: List<Item>, val text: String, val originalId: String)

data class AiTests(val results: List<AiCaseResult>, val running: String?, val problem: String? = null)

/** What the backup buttons last did. */
sealed interface BackupStep {
    data class Said(val message: String) : BackupStep
    data class Problem(val message: String) : BackupStep
    /** The file is fine. Nothing changes until the person says so. */
    data class Ready(val file: BackupFile) : BackupStep
}

enum class Screen { DUMP, TODAY, SAVED, SETTINGS, CHECKS, DEBUG }

class MainViewModel(private val services: Services) : ViewModel() {
    private val store = services.store
    val data: StateFlow<AppData> = store.data
    val model: StateFlow<ModelState> = services.models.state

    var screen by mutableStateOf(Screen.DUMP)
    var work by mutableStateOf<Work>(Work.Idle)
        private set

    /** The text box. Every change also goes to the store, so it survives the app closing. */
    var draft by mutableStateOf(store.data.value.draft)
        private set

    var lastDump by mutableStateOf<LastDump?>(null)
        private set
    var canUndo by mutableStateOf<Undo?>(null)
        private set
    var aiTests by mutableStateOf<AiTests?>(null)
        private set
    var now: LocalDateTime by mutableStateOf(services.clock())
        private set
    val today: LocalDate get() = now.toLocalDate()

    /** The saved item whose edit box is open. */
    var editing by mutableStateOf<String?>(null)

    /** The phone's settings that can stop reminders, looked at again every time the app comes back. */
    var checks by mutableStateOf(services.phone.checks())
        private set
    var backup by mutableStateOf<BackupStep?>(null)

    /** What was here before a backup was loaded, so that can be taken back. */
    var beforeBackup by mutableStateOf<AppData?>(null)
        private set

    /** True while the AI is choosing lists. */
    var makingLists by mutableStateOf(false)
        private set

    private var job: Job? = null
    private var listJob: Job? = null
    private var undoTimer: Job? = null
    private var testJob: Job? = null

    init {
        viewModelScope.launch {
            // Load the AI as soon as there is a model, so the first sort doesn't have to wait for it.
            services.models.state.collect { state ->
                if (state is ModelState.Ready) {
                    try {
                        services.ai.prepare(state.model)
                        makeLists()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Only noted here. Pressing "Sort it" tries again and shows the problem.
                        noteError("Loading the AI failed: ${e.describe()}")
                    }
                }
            }
        }
    }

    fun back() {
        screen = if (screen == Screen.CHECKS) Screen.SETTINGS else Screen.DUMP
    }

    fun type(text: String) {
        draft = text
        store.update { it.copy(draft = text) }
        if (work is Work.Problem) work = Work.Idle
        if (canUndo == null) lastDump = null
    }

    /** Called every minute while the app is open, so "Tomorrow" turns into "Today" at midnight. */
    fun checkDate() {
        now = services.clock()
    }

    fun recheckPhone() {
        checks = services.phone.checks()
    }

    fun openPage(context: Context, check: Check) = services.phone.open(context, check)

    fun sort() {
        val ready = model.value as? ModelState.Ready ?: return
        val text = draft
        if (text.isBlank()) {
            work = Work.Problem("There's nothing to sort yet. Type something first!")
            return
        }
        stopAiTests()
        stopMakingLists()
        job?.cancel()
        forgetUndo()
        lastDump = null
        work = Work.LoadingAi
        job = viewModelScope.launch { sort(text, ready.model) }
    }

    private suspend fun sort(text: String, model: InstalledModel) {
        try {
            services.ai.prepare(model)
            val began = System.nanoTime()
            val before = store.data.value.saved
            val dumpNumber = (before.maxOfOrNull { it.changedAt } ?: 0) + 1
            val result = Sorter(services.ai, services.dayFirst, services.clock)
                .sort(text, before, dumpNumber) { part, total -> work = Work.Sorting(part, total) }
            val tookMs = (System.nanoTime() - began) / 1_000_000
            if (store.data.value.saved != before) {
                work = Work.Problem("You changed your saved lists while I was sorting, so I didn't touch them. Tap Sort it again.")
                return
            }
            val original = Original(text, System.currentTimeMillis())
            // One update, so a crash can never leave the items saved but the original text gone.
            store.update { old ->
                old.copy(
                    draft = "",
                    saved = result.items,
                    originals = old.originals + original,
                    debug = old.debug.copy(sortMs = tookMs),
                )
            }
            draft = ""
            lastDump = LastDump(result.changes, result.skipped)
            offerUndo(Undo(before, text, original.id))
            work = Work.Idle
            makeLists()
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadReplyException) {
            noteError("The AI's reply was rejected twice: ${e.problem}. Reply: ${e.reply.take(600)}")
            work = Work.Problem("The AI's answer didn't pass the checks, even after a second try. Your words are safe. Try again, or split them into smaller bits.")
        } catch (e: Exception) {
            noteError("Sorting failed: ${e.describe()}")
            work = Work.Problem("The AI hit a problem. Your words are safe. Try again, or open the debug screen to see what happened.")
        }
    }

    fun cancel() {
        job?.cancel()
        work = Work.Idle
    }

    fun dismissProblem() {
        work = Work.Idle
    }

    // Lists. The AI makes them up, after the things themselves are safely saved.

    /** Finds a list for everything that isn't in one yet. If that fails, things just stay outside a list until next time. */
    private fun makeLists() {
        val ready = model.value as? ModelState.Ready ?: return
        if (work is Work.LoadingAi || work is Work.Sorting || aiTests?.running != null) return
        if (store.data.value.saved.none { it.list == null }) return
        stopMakingLists()
        makingLists = true
        listJob = viewModelScope.launch {
            try {
                services.ai.prepare(ready.model)
                Filer(services.ai).file(store.data.value.saved) { names ->
                    // Only fills in blanks, so anything changed by hand in the meantime wins.
                    store.update { old -> old.copy(saved = old.saved.map { if (it.list == null) it.copy(list = names[it.id]) else it }) }
                }
                makingLists = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                noteError("Making lists failed: ${e.describe()}")
                makingLists = false
            }
        }
    }

    private fun stopMakingLists() {
        listJob?.cancel()
        makingLists = false
    }

    // What the last dump did

    fun undo() {
        val undo = canUndo ?: return
        stopMakingLists()
        store.update { old ->
            old.copy(
                saved = undo.saved,
                originals = old.originals.filterNot { it.id == undo.originalId },
                // Anything typed since then is kept underneath.
                draft = listOf(undo.text, old.draft).filter { it.isNotBlank() }.joinToString("\n"),
            )
        }
        draft = store.data.value.draft
        forgetUndo()
        lastDump = null
        makeLists()
    }

    fun addSkipped(phrase: String) {
        val dump = lastDump ?: return
        val item = Item(phrase.replaceFirstChar { it.uppercase() }, changedAt = store.data.value.saved.maxOfOrNull { it.changedAt } ?: 0)
        store.update { it.copy(saved = it.saved + item) }
        lastDump = dump.copy(changes = dump.changes + Change(ChangeKind.ADDED, null, item), skipped = dump.skipped - phrase)
        makeLists()
    }

    private fun offerUndo(undo: Undo) {
        undoTimer?.cancel()
        canUndo = undo
        undoTimer = viewModelScope.launch {
            delay(UNDO_MILLIS)
            canUndo = null
        }
    }

    /** Undo puts everything back as it was before the dump, so it can't be offered after a change by hand. */
    private fun forgetUndo() {
        undoTimer?.cancel()
        canUndo = null
    }

    // Reminders

    /** From tapping a reminder. */
    fun open(id: String) {
        if (id == Reminders.TEST) {
            screen = Screen.CHECKS
            return
        }
        screen = Screen.TODAY
        editing = id.takeIf { data.value.saved.any { it.id == id } }
    }

    fun remindBefore(minutes: Int) = store.update { it.copy(reminderSettings = it.reminderSettings.copy(minutesBefore = minutes)) }

    fun remindAt(time: ClockTime) =
        store.update { it.copy(reminderSettings = it.reminderSettings.copy(dayHour = time.hour, dayMinute = time.minute)) }

    fun sendTestReminder() = services.alarms.sendTest()

    /** What the edit box says about the item as it is right now, before saving. */
    fun reminderFor(item: Item): String {
        val next = with(data.value) { Reminders.next(item, reminderSettings, reminders.sent, now) }
        return when {
            item.done -> "No reminder, because it's done."
            item.hasWhen && item.time?.sure == false -> "Pick am or pm, then I can remind you on time."
            next != null -> "Next reminder: ${WhenText.date(next.at.toLocalDate(), today)} ${WhenText.time(ClockTime(next.at.hour, next.at.minute, true))}"
            item.date == null -> "Add a date and I'll remind you."
            else -> "No more reminders for this one."
        }
    }

    /** Someone said am or pm right after a dump. It's part of the same dump, so Undo still works. */
    fun fixTime(id: String, pm: Boolean) {
        store.update { old -> old.copy(saved = old.saved.map { if (it.id == id) it.sure(pm) else it }) }
        lastDump = lastDump?.let { dump ->
            dump.copy(changes = dump.changes.map { change -> change.copy(after = change.after?.let { if (it.id == id) it.sure(pm) else it }) })
        }
    }

    // Backup

    fun saveBackup(file: Uri) = viewModelScope.launch {
        backup = try {
            val text = Backup.write(data.value, System.currentTimeMillis())
            withContext(Dispatchers.IO) {
                services.context.contentResolver.openOutputStream(file, "wt")!!.use { it.write(text.toByteArray()) }
                // Read it back, because a backup that doesn't load is worse than none.
                Backup.read(readText(file), services.dayFirst)
            }
            BackupStep.Said("Saved! Your backup has ${count(data.value.saved.size, "thing")} in it.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            noteError("Saving a backup failed: ${e.describe()}")
            BackupStep.Problem("The backup didn't save. Try a different folder.")
        }
    }

    /** Only looks. [loadBackup] is what replaces things. */
    fun checkBackup(file: Uri) = viewModelScope.launch {
        backup = try {
            BackupStep.Ready(withContext(Dispatchers.IO) { Backup.read(readText(file), services.dayFirst) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadBackupException) {
            BackupStep.Problem("${e.message} Nothing was changed.")
        } catch (e: Exception) {
            noteError("Reading a backup failed: ${e.describe()}")
            BackupStep.Problem("I couldn't open that file. Nothing was changed.")
        }
    }

    fun loadBackup(file: BackupFile) {
        beforeBackup = data.value
        replaceEverything(file.data)
        backup = BackupStep.Said("Loaded! You now have ${count(file.data.saved.size, "thing")}.")
    }

    fun undoBackup() {
        replaceEverything(beforeBackup ?: return)
        beforeBackup = null
        backup = BackupStep.Said("Your old things are back.")
    }

    private fun replaceEverything(with: AppData) {
        cancel()
        stopMakingLists()
        forgetUndo()
        lastDump = null
        editing = null
        store.update { it.copy(draft = with.draft, saved = with.saved, originals = with.originals, reminderSettings = with.reminderSettings) }
        draft = with.draft
        store.writeNow()
        makeLists()
    }

    private fun readText(file: Uri): String {
        val bytes = services.context.contentResolver.openInputStream(file)!!.use { it.readNBytes(Backup.MAX_BYTES + 1) }
        if (bytes.size > Backup.MAX_BYTES) throw BadBackupException("That file is much too big to be a Brain Dump backup.")
        return bytes.decodeToString()
    }

    // Saved lists

    fun toggleDone(id: String) = changeSaved { saved -> saved.map { if (it.id == id) it.ticked(today) else it } }

    fun deleteSaved(id: String) = changeSaved { saved -> saved.filterNot { it.id == id } }

    fun edit(item: Item) {
        if (item.text.isBlank()) return
        changeSaved { saved ->
            // Typing "health" means the "Health" list that's already there.
            val typed = item.list?.trim()?.ifEmpty { null }
            val list = saved.firstNotNullOfOrNull { other -> other.list?.takeIf { it.equals(typed, ignoreCase = true) } } ?: typed
            saved.map { if (it.id == item.id) item.copy(text = item.text.trim(), list = list, notLists = item.notLists.filterNot { name -> ListTalk.sameList(list, name) }.toSet()) else it }
        }
        if (item.list.isNullOrBlank()) makeLists()
    }

    private fun changeSaved(change: (List<Item>) -> List<Item>) {
        forgetUndo()
        lastDump = null
        store.update { it.copy(saved = change(it.saved)) }
    }

    fun deleteOriginal(id: String) = store.update { data -> data.copy(originals = data.originals.filterNot { it.id == id }) }

    // The model

    fun onMobileData() = services.onMobileData()
    fun download() = services.models.download()
    fun stopDownload() = services.models.stop()
    fun chooseFile(uri: Uri) = services.models.chooseFile(uri)

    fun removeModel() {
        stopAiTests()
        stopMakingLists()
        cancel()
        viewModelScope.launch {
            services.ai.unload()
            services.models.remove()
            store.update { it.copy(debug = it.debug.copy(loadMs = null, sortMs = null)) }
            screen = Screen.DUMP
        }
    }

    fun switchProcessor() {
        val ready = model.value as? ModelState.Ready
        stopAiTests()
        stopMakingLists()
        cancel()
        store.update { it.copy(debug = it.debug.copy(useCpu = !it.debug.useCpu)) }
        viewModelScope.launch {
            try {
                if (ready != null) services.ai.prepare(ready.model)
                makeLists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                noteError("Loading the AI failed: ${e.describe()}")
            }
        }
    }

    // Testing the real AI, on made-up items only. Nothing here reads or writes the saved lists.

    fun runAiTests() {
        val ready = model.value as? ModelState.Ready ?: return
        if (work is Work.LoadingAi || work is Work.Sorting) return
        testJob?.cancel()
        stopMakingLists()
        aiTests = AiTests(emptyList(), MUST_PASS.first().name)
        testJob = viewModelScope.launch {
            try {
                services.ai.prepare(ready.model)
                for (case in MUST_PASS) {
                    aiTests = aiTests?.copy(running = case.name)
                    val result = AiCaseRunner(services.ai).run(case)
                    aiTests = aiTests?.let { it.copy(results = it.results + result) }
                }
                aiTests = aiTests?.copy(running = null)
                makeLists()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                noteError("The AI tests failed to run: ${e.describe()}")
                aiTests = aiTests?.copy(running = null, problem = "The AI didn't load: ${e.message}")
            }
        }
    }

    fun stopAiTests() {
        if (aiTests?.running == null) return
        testJob?.cancel()
        aiTests = aiTests?.copy(running = null, problem = "Stopped before the end.")
        makeLists()
    }

    fun aiTestReport(): String {
        val tests = aiTests ?: return ""
        return buildString {
            appendLine("Brain Dump ${BuildConfig.VERSION_NAME} AI tests: ${tests.results.count { it.passed }} of ${MUST_PASS.size} passed")
            appendLine("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            appendLine("Model: ${modelName()} on ${data.value.debug.backend ?: "nothing"}, loaded in ${seconds(data.value.debug.loadMs)}")
            tests.problem?.let(::appendLine)
            for (result in tests.results) {
                appendLine()
                appendLine("${if (result.passed) "PASS" else "FAIL"}: ${result.case.name}, ${seconds(result.millis)}")
                result.case.dumps.forEach { appendLine("Dump: $it") }
                result.replies.forEach { appendLine("AI: $it") }
                appendLine("Ended up with: ${result.saved.joinToString("; ").ifEmpty { "nothing saved" }}")
                if (!result.passed) appendLine("Should be: ${result.shouldBe.joinToString("; ").ifEmpty { "nothing saved" }}")
                result.error?.let { appendLine("Error: $it") }
            }
        }.trim()
    }

    fun modelName(): String = (model.value as? ModelState.Ready)?.model?.name ?: "No model installed"

    fun debugReport(): String = with(data.value.debug) {
        listOf(
            "Brain Dump ${BuildConfig.VERSION_NAME}",
            "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            "Model: ${modelName()}",
            "Running on: ${backend ?: "Not loaded"}",
            "Load time: ${seconds(loadMs)}",
            "Sorting time: ${seconds(sortMs)}",
            "Last error: ${lastError ?: "None"}",
        ).joinToString("\n")
    }

    private fun noteError(message: String) {
        store.update { it.copy(debug = it.debug.copy(lastError = message)) }
    }
}

/** "1 thing", "2 things" */
fun count(number: Int, what: String) = "$number $what${if (number == 1) "" else "s"}"

private const val UNDO_MILLIS = 8_000L

fun seconds(ms: Long?): String = if (ms == null) "Not yet" else "%.1f seconds".format(ms / 1000.0)
