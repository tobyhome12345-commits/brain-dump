package app.braindump.remind

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class CheckState { GOOD, PROBLEM, CANT_TELL }

/** One line on the Reminders check screen. */
data class Check(
    val name: String,
    val state: CheckState,
    val detail: String,
    /** True when reminders won't come, or may stop coming. Only these make the warning on the main screen. */
    val stopsReminders: Boolean = false,
    val steps: List<String> = emptyList(),
    val button: String? = null,
    /** Tried in order, because not every phone has every settings page. */
    val pages: List<Intent> = emptyList(),
    /** Android can ask for this one with a pop-up instead of a settings page. */
    val askPermission: Boolean = false,
)

/** Looks at the phone's settings that can stop reminders. */
class Phone(private val context: Context) {
    private val packageUri = Uri.fromParts("package", context.packageName, null)
    private val appPage = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    private val notificationPage = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    private val channelPage = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, Alarms.CHANNEL)

    fun checks(): List<Check> = listOfNotNull(notifications(), sound(), exactAlarms(), battery(), sleepingApps())

    fun open(context: Context, check: Check) {
        for (page in check.pages + appPage) {
            try {
                return context.startActivity(page)
            } catch (_: ActivityNotFoundException) {
            } catch (_: SecurityException) {
                // A page this phone keeps to itself. Try the next one.
            }
        }
    }

    private fun notifications(): Check {
        val name = "Notifications allowed"
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(Alarms.CHANNEL)
        return when {
            !manager.areNotificationsEnabled() -> Check(
                name, CheckState.PROBLEM, "Notifications are off for Brain Dump, so you won't see any reminders.", true,
                button = "Turn on notifications", pages = listOf(notificationPage), askPermission = true,
            )
            channel?.importance == NotificationManager.IMPORTANCE_NONE -> Check(
                name, CheckState.PROBLEM, "The \"Reminders\" kind of notification is switched off for Brain Dump.", true,
                button = "Turn on Reminders", pages = listOf(channelPage, notificationPage),
            )
            else -> Check(name, CheckState.GOOD, "Reminders can pop up.")
        }
    }

    private fun sound(): Check {
        val name = "Reminder sound on"
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = manager.getNotificationChannel(Alarms.CHANNEL)
        val audio = context.getSystemService(AudioManager::class.java)
        val soundPage = Intent(Settings.ACTION_SOUND_SETTINGS)
        fun problem(detail: String, button: String, vararg pages: Intent) = Check(name, CheckState.PROBLEM, detail, button = button, pages = pages.toList())
        return when {
            channel != null && (channel.importance < NotificationManager.IMPORTANCE_DEFAULT || channel.sound == null) ->
                problem("Reminders are set to silent, so they're easy to miss.", "Turn the sound on", channelPage, notificationPage)
            manager.currentInterruptionFilter !in listOf(NotificationManager.INTERRUPTION_FILTER_ALL, NotificationManager.INTERRUPTION_FILTER_UNKNOWN) ->
                problem("Do Not Disturb is on right now. Reminders wait quietly until it's off.", "Open sound settings", soundPage)
            audio.ringerMode == AudioManager.RINGER_MODE_SILENT -> problem("Your phone is on silent, so reminders won't make a sound.", "Open sound settings", soundPage)
            audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE -> problem("Your phone is on vibrate, so reminders buzz but don't make a sound. That's fine if you want it like that.", "Open sound settings", soundPage)
            audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION) == 0 -> problem("Your notification volume is all the way down.", "Open sound settings", soundPage)
            else -> Check(name, CheckState.GOOD, "You'll hear them.")
        }
    }

    private fun exactAlarms(): Check {
        val name = "Exact alarms allowed"
        return if (context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()) Check(name, CheckState.GOOD, "Reminders can come at the exact minute.")
        else Check(
            name, CheckState.PROBLEM, "The phone won't let Brain Dump use exact times, so reminders could be late.", true,
            button = "Allow exact alarms", pages = listOf(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)),
        )
    }

    // Google Play has rules about asking for this. It's not in the Play Store, and reminders are what the exception is for.
    @SuppressLint("BatteryLife")
    private fun battery(): Check {
        val name = "Battery not restricted"
        return when {
            context.getSystemService(ActivityManager::class.java).isBackgroundRestricted -> Check(
                name, CheckState.PROBLEM, "Battery is set to Restricted for Brain Dump, which stops reminders.", true,
                steps = listOf("Tap the button below", "Tap Battery", "Pick Unrestricted"), button = "Open Brain Dump's settings", pages = listOf(appPage),
            )
            !context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName) -> Check(
                name, CheckState.PROBLEM, "The phone is allowed to slow Brain Dump down to save battery. If you don't open it for a few days, reminders could stop.", true,
                button = "Let it run", pages = listOf(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)),
            )
            else -> Check(name, CheckState.GOOD, "Set to Unrestricted.")
        }
    }

    /** Samsung puts apps it thinks are unused to sleep, which stops their alarms. It doesn't tell apps if they are on the list. */
    private fun sleepingApps(): Check? {
        if (!Build.MANUFACTURER.equals("samsung", ignoreCase = true)) return null
        return Check(
            "Samsung sleeping apps", CheckState.CANT_TELL,
            "Samsung doesn't let apps check this one, so you'll need to look. A sleeping app can't remind you.",
            steps = listOf(
                "Open Settings, then Battery, then Background usage limits",
                "Tap Never auto sleeping apps (it might say Never sleeping apps)",
                "Tap +, pick Brain Dump, then tap Add",
                "Go back and make sure Brain Dump isn't in Sleeping apps or Deep sleeping apps",
            ),
            button = "Open the Samsung page",
            // From Samsung's developer site: 2 is the "never sleeping" list.
            pages = listOf(
                Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2),
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            ),
        )
    }
}
