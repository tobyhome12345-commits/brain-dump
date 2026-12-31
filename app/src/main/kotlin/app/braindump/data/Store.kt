package app.braindump.data

import android.util.AtomicFile
import app.braindump.core.Item
import app.braindump.core.ReminderSettings
import app.braindump.core.ReminderState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/** Only read from version 1.0's files, where items were checked before saving. */
@Serializable
data class Review(val original: String, val items: List<Item>)

/** The ramble behind a set of saved items, kept so the person's own words are never lost. */
@Serializable
data class Original(val text: String, val savedAt: Long, val id: String = UUID.randomUUID().toString())

@Serializable
data class DebugInfo(
    val backend: String? = null,
    val loadMs: Long? = null,
    val sortMs: Long? = null,
    val lastError: String? = null,
    /** True when the GPU crashed or the person switched to CPU on the debug screen. */
    val useCpu: Boolean = false,
)

@Serializable
data class AppData(
    /** Files without a version come from version 1.0. */
    val version: Int = 1,
    val draft: String = "",
    val review: Review? = null,
    val saved: List<Item> = emptyList(),
    val originals: List<Original> = emptyList(),
    val debug: DebugInfo = DebugInfo(),
    val reminderSettings: ReminderSettings = ReminderSettings(),
    val reminders: ReminderState = ReminderState(),
)

/** Everything the app remembers, in one small file that is rewritten after every change. */
class Store(private val file: File, scope: CoroutineScope, private val dayFirst: Boolean = true) {
    private val json = Json { ignoreUnknownKeys = true }
    private val atomicFile = AtomicFile(file)
    private val state = MutableStateFlow(load())
    val data: StateFlow<AppData> = state.asStateFlow()

    // Null, so an upgraded file is written straight away.
    @Volatile private var written: AppData? = null

    init {
        // Slow disk? Then only the newest version is written; older ones are skipped.
        scope.launch(Dispatchers.IO) { state.collect { writeNow() } }
    }

    fun update(change: (AppData) -> AppData) = state.update(change)

    /** Writes any unsaved change before returning. Called when the app goes to the background. */
    @Synchronized
    fun writeNow() {
        val latest = state.value
        if (latest === written) return
        val stream = atomicFile.startWrite()
        try {
            stream.write(json.encodeToString(latest).toByteArray())
            atomicFile.finishWrite(stream)
            written = latest
        } catch (e: java.io.IOException) {
            // The old file is still intact. The next change, or leaving the app, tries again.
            atomicFile.failWrite(stream)
        }
    }

    private fun load(): AppData {
        val text = try {
            atomicFile.readFully().decodeToString()
        } catch (_: java.io.FileNotFoundException) {
            return AppData(version = Upgrade.VERSION)
        }
        return try {
            val data = json.decodeFromString<AppData>(text)
            // Kept in case the upgrade ever gets something wrong.
            if (data.version < Upgrade.VERSION) File(file.path + ".v${data.version}-backup").writeText(text)
            Upgrade.run(data, dayFirst)
        } catch (e: IllegalArgumentException) {
            // Never overwrite something we can't read: keep a copy to rescue words from.
            File(file.path + ".unreadable-${System.currentTimeMillis()}").writeText(text)
            AppData(version = Upgrade.VERSION, debug = DebugInfo(lastError = "Saved data could not be read (a copy was kept): ${e.message?.take(200)}"))
        }
    }
}
