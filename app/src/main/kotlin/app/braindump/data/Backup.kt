package app.braindump.data

import app.braindump.core.ClockTime
import app.braindump.core.ReminderState
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What's in a backup file: everything except the AI model, which can be downloaded again. */
@Serializable
data class BackupFile(val app: String, val madeAt: Long, val data: AppData)

class BadBackupException(message: String) : Exception(message)

object Backup {
    private const val APP = "Brain Dump"
    const val MAX_BYTES = 20_000_000
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    fun write(data: AppData, nowMillis: Long): String =
        json.encodeToString(BackupFile(APP, nowMillis, data.copy(debug = DebugInfo(), reminders = ReminderState())))

    /** Reads and checks a file without changing anything. The message of the exception is shown to the person. */
    fun read(text: String, dayFirst: Boolean): BackupFile {
        val file = try {
            json.decodeFromString<BackupFile>(text)
        } catch (_: SerializationException) {
            throw BadBackupException("That isn't a Brain Dump backup, or part of it is missing.")
        } catch (_: IllegalArgumentException) {
            throw BadBackupException("That backup is damaged, so I can't read it.")
        }
        if (file.app != APP) throw BadBackupException("That isn't a Brain Dump backup.")
        if (file.data.version > Upgrade.VERSION) throw BadBackupException("That backup is from a newer version of Brain Dump. Update the app first.")
        val data = Upgrade.run(file.data, dayFirst, nowMillis = file.madeAt)
        if (!makesSense(data)) throw BadBackupException("That backup is damaged, so I can't use it.")
        return file.copy(data = data)
    }

    /** Someone could have changed the file by hand. Nothing in it may be able to break the app. */
    private fun makesSense(data: AppData): Boolean {
        fun ok(time: ClockTime) = time.minute in 0..59 && time.hour in (if (time.sure) 0..23 else 1..12)
        val items = data.saved.all { item ->
            val repeat = item.repeat
            item.id.isNotBlank() && item.text.isNotBlank() && listOfNotNull(item.time, item.end).all(::ok) && (item.end == null || item.time != null) &&
                (item.remind == null || item.remind!! in 0..MAX_MINUTES) && (repeat == null || (repeat.interval in 1..1000 && repeat.days.all { it in 1..7 }))
        }
        val settings = data.reminderSettings
        return items && data.saved.distinctBy { it.id }.size == data.saved.size && data.originals.distinctBy { it.id }.size == data.originals.size &&
            settings.minutesBefore in 0..MAX_MINUTES && settings.dayHour in 0..23 && settings.dayMinute in 0..59
    }

    private const val MAX_MINUTES = 7 * 24 * 60
}
