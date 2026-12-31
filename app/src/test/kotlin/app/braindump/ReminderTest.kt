package app.braindump

import android.Manifest
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.UserManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import app.braindump.core.ReminderSettings
import app.braindump.remind.Alarms
import app.braindump.remind.CheckState
import app.braindump.remind.ReminderReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Reminders, the settings check, Today and backups, from the screens down to Android's (pretend) alarms and notifications. */
class ReminderTest : ScreenTest() {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    private fun at(hour: Int, minute: Int = 0, day: Int = 13): LocalDateTime = LocalDateTime.of(2027, 1, day, hour, minute)

    private fun nextAlarm(): LocalDateTime? = shadowOf(alarms).scheduledAlarms.singleOrNull()?.let {
        assertTrue("must be the kind that wakes the phone", it.alarmClockInfo != null)
        Instant.ofEpochMilli(it.alarmClockInfo!!.triggerTime).atZone(ZoneId.systemDefault()).toLocalDateTime()
    }
    private fun waitForAlarm(time: LocalDateTime?) = try {
        ui.waitUntil(5_000) { nextAlarm() == time }
    } catch (e: Throwable) {
        throw AssertionError("The alarm is ${nextAlarm()}, not $time", e)
    }
    private fun shown() = notifications.activeNotifications.associate {
        it.notification.extras.getString(Notification.EXTRA_TITLE) to it.notification.extras.getString(Notification.EXTRA_TEXT)
    }

    /** Time passes until the alarm, which goes off the way Android does it. */
    private fun ring() {
        val alarm = shadowOf(alarms).scheduledAlarms.single()
        now = nextAlarm()!!
        alarms.cancelAll()
        alarm.operation!!.send()
        ShadowLooper.idleMainLooper()
    }
    private fun press(button: String) {
        notifications.activeNotifications.single().notification.actions.single { it.title == button }.actionIntent.send()
        ShadowLooper.idleMainLooper()
    }
    private fun broadcast(action: String) = ReminderReceiver().onReceive(context, Intent(action))
    private fun dump(text: String) {
        type(text)
        sortNow()
        see("Undo")
    }

    @Test
    fun `a reminder comes once, and Done ticks it off`() {
        open()
        dump("dentist today at 4pm")
        waitForAlarm(at(15, 30))
        ring()
        assertEquals(mapOf("Dentist" to "Today 4:00 pm"), shown())
        waitForAlarm(null)
        broadcast(Intent.ACTION_TIME_CHANGED)
        assertEquals(1, shown().size)
        press("Done")
        assertTrue(store.data.value.saved.single().done)
        assertEquals(emptyMap<String, String>(), shown())
    }

    @Test
    fun `snooze buzzes again in 10 minutes, and repeating things move on`() {
        open()
        dump("swim every wednesday at 5pm")
        waitForAlarm(at(16, 30))
        ring()
        now = at(16, 32)
        press("Snooze 10 minutes")
        assertEquals(emptyMap<String, String>(), shown())
        waitForAlarm(at(16, 42))
        ring()
        assertEquals(mapOf("Swim" to "Today 5:00 pm"), shown())
        // Done the next morning still means yesterday's swim, not next week's.
        now = at(9, day = 14)
        press("Done")
        waitForAlarm(at(16, 30, 20))
        assertEquals(listOf("Swim|Wed 20 Jan 5:00 pm, every Wednesday"), saved())
    }

    @Test
    fun `the reminder follows edits, moves, ticks, deletes and undo`() {
        open()
        dump("dentist today at 4pm")
        waitForAlarm(at(15, 30))
        type("dentist moved to friday")
        sortNow()
        see("Updated")
        waitForAlarm(at(15, 30, 15))
        tap("Undo")
        waitForAlarm(at(15, 30))

        tap("Today")
        tap("Dentist")
        see("Next reminder: Today 3:30 pm")
        ui.onNodeWithText("10 minutes before").performScrollTo().performClick()
        see("Next reminder: Today 3:50 pm")
        screenshot("30-edit-reminder")
        ui.onNodeWithText("Save").performScrollTo().performClick()
        waitForAlarm(at(15, 50))
        ui.onNodeWithContentDescription("Done: Dentist").performClick()
        waitForAlarm(null)
        tap("Saved lists")
        ui.onNodeWithContentDescription("Done: Dentist").performClick()
        waitForAlarm(at(15, 50))
        ui.onNodeWithContentDescription("Delete Dentist").performClick()
        waitForAlarm(null)
    }

    @Test
    fun `an unclear time is asked about straight away, and Undo still works`() {
        open()
        dump("dentist 6:30 tomorrow")
        see("Is that am or pm?")
        screenshot("31-am-or-pm-after-dump")
        waitForAlarm(at(8, day = 14))
        tap("pm")
        see("tomorrow 6:30 pm")
        waitForAlarm(at(18, day = 14))
        tap("Undo")
        waitForAlarm(null)
        assertEquals(emptyList<String>(), saved())
    }

    @Test
    fun `settings change when reminders come`() {
        open()
        dump("dentist tomorrow at 4pm, bins on friday")
        waitForAlarm(at(15, 30, 14))
        ui.onNodeWithContentDescription("Settings").performClick()
        screenshot("32-settings")
        tap("1 day before")
        waitForAlarm(at(16))
        ring()
        assertEquals(mapOf("Dentist" to "Tomorrow 4:00 pm"), shown())
        waitForAlarm(at(8, day = 15))
        tap("Things with no time: 8:00 am")
        screenshot("33-day-time")
        store.update { it.copy(reminderSettings = ReminderSettings(1440, 7, 45)) }
        waitForAlarm(at(7, 45, 15))
    }

    @Test
    fun `tapping a reminder opens its item, even after the app was closed`() {
        open()
        dump("dentist today at 4pm")
        waitForAlarm(at(15, 30))
        ring()
        val tapped = shadowOf(notifications.activeNotifications.single().notification.contentIntent).savedIntent
        scenario!!.close()
        scenario = ActivityScenario.launch(tapped)
        see("No more reminders for this one.")
        ui.onNodeWithText("Edit").assertIsDisplayed()
        tap("Cancel")
        // While it's open too, and for something that's gone.
        scenario!!.onActivity { it.startActivity(tapped) }
        ui.waitForIdle()
        scenario!!.onActivity { activity -> ViewModelProvider(activity)[MainViewModel::class.java].open("gone") }
        see("Today")
        ui.onNodeWithText("Edit").assertDoesNotExist()
    }

    @Test
    fun `alarms come back after a restart, an update and time changes`() {
        open()
        dump("dentist today at 4pm")
        waitForAlarm(at(15, 30))
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            alarms.cancelAll()
            assertNull(nextAlarm())
            broadcast(action)
            assertEquals(action, at(15, 30), nextAlarm())
        }
        // All of these really are in the manifest.
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            assertEquals(action, 1, context.packageManager.queryBroadcastReceivers(Intent(action).setPackage(context.packageName), 0).size)
        }
        // The phone was off at 3:30.
        now = at(15, 45)
        broadcast(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(mapOf("Dentist" to "Today 4:00 pm"), shown())
    }

    @Test
    fun `before the first unlock a stand-in shows no words, then the real one takes over`() {
        // The clock before unlocking is the real one, so this uses real days.
        now = LocalDateTime.now().minusDays(1)
        open()
        dump("dentist today at 11:59pm")
        ui.waitUntil(5_000) { nextAlarm() != null }
        waitForLists()
        store.writeNow()
        val before = file.readText()
        val users = shadowOf(context.getSystemService(UserManager::class.java))
        users.setUserUnlocked(false)
        alarms.cancelAll()
        broadcast(Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(mapOf("You have a reminder" to "Unlock your phone to see it."), shown())
        broadcast(Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(before, file.readText())

        users.setUserUnlocked(true)
        now = LocalDateTime.now()
        broadcast(Intent.ACTION_BOOT_COMPLETED)
        assertEquals(setOf("Dentist"), shown().keys)
    }

    @Test
    fun `the check screen says what is wrong and opens the right page`() {
        open()
        fun problems() = context.let { app.braindump.remind.Phone(it).checks() }.filter { it.state == CheckState.PROBLEM }
        assertEquals(emptyList<Any>(), problems())
        ui.onNodeWithText("Something could stop your reminders").assertDoesNotExist()

        ShadowBuild.setManufacturer("samsung")
        shadowOf(context as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(false)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(context.packageName, false)
        context.getSystemService(AudioManager::class.java).ringerMode = AudioManager.RINGER_MODE_VIBRATE
        scenario!!.moveToState(androidx.lifecycle.Lifecycle.State.STARTED).moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        screenshot("34-warning")
        tap("Something could stop your reminders")
        see("4 things to look at")
        screenshot("35-checks-problems")
        ui.onNodeWithText("Open the Samsung page").performScrollTo()
        screenshot("36-checks-samsung")

        fun page(button: String): Intent {
            ui.onNodeWithText(button).performScrollTo().performClick()
            ui.waitForIdle()
            return generateSequence { shadowOf(context).nextStartedActivity }.last()
        }
        assertEquals("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY", page("Open the Samsung page").action)
        assertEquals(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, page("Let it run").action)
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, page("Allow exact alarms").action)
        assertEquals(Settings.ACTION_SOUND_SETTINGS, page("Open sound settings").action)

        shadowOf(context.getSystemService(ActivityManager::class.java)).setBackgroundRestricted(true)
        assertTrue(problems().any { "Restricted" in it.detail && it.stopsReminders })
        shadowOf(notifications).setNotificationsEnabled(true)
        val channel = notifications.getNotificationChannel(Alarms.CHANNEL)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        channel.setSound(null, null)
        assertTrue(problems().any { "silent" in it.detail && !it.stopsReminders })
    }

    @Test
    fun `the test reminder comes a minute later`() {
        open()
        ui.onNodeWithContentDescription("Settings").performClick()
        tap("Reminders check")
        screenshot("37-checks-good")
        tap("Send a test reminder in 1 minute")
        see("It's coming at 10:01 am")
        waitForAlarm(at(10, 1))
        ring()
        assertEquals(setOf("Test reminder"), shown().keys)
        waitForAlarm(null)
    }

    @Test
    fun `today shows late things, today and tomorrow in one place`() {
        open()
        dump("maths homework yesterday, dentist today at 4pm, swim every thursday at 5pm, plant seeds in 3 weeks, bins tonight, vet today at 9am")
        store.update { data -> data.copy(saved = data.saved.map { if (it.text == "Maths homework yesterday" || it.text == "Maths homework") it.copy(text = "Maths homework", date = now.toLocalDate().minusDays(1)) else it }) }
        tap("Today")
        see("Late")
        fun top(text: String) = ui.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Late") < top("Maths homework") && top("Maths homework") < top("Vet") && top("Vet") < top("Dentist") && top("Dentist") < top("Tomorrow") && top("Tomorrow") < top("Swim"))
        ui.onNodeWithText("Plant seeds").assertDoesNotExist()
        screenshot("38-today")
    }

    @Test
    fun `a backup saves everything, is checked first, and only replaces after a yes`() {
        open()
        dump("dentist today at 4pm, buy milk")
        waitForLists()
        type("half a thought")
        store.update { it.copy(reminderSettings = ReminderSettings(10, 7, 0)) }
        lateinit var vm: MainViewModel
        scenario!!.onActivity { vm = ViewModelProvider(it)[MainViewModel::class.java] }
        val uri = Uri.parse("content://files/backup.json")
        val resolver = shadowOf(context.contentResolver)
        val out = ByteArrayOutputStream()
        fun has(bytes: () -> ByteArray) = resolver.registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes()) }
        resolver.registerOutputStreamSupplier(uri) { out }
        has(out::toByteArray)
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.runOnUiThread { vm.saveBackup(uri) }
        see("Saved! Your backup has 2 things in it.")
        val good = out.toString()
        val before = store.data.value

        ui.runOnUiThread { store.update { it.copy(saved = it.saved.take(1).map { item -> item.copy(id = "x", text = "Something new") }, originals = emptyList()) }; vm.type("") }
        ui.waitUntil(5_000) { store.data.value.reminders.waiting.singleOrNull()?.item == "x" }
        val changed = store.data.value
        fun check(text: String) {
            has { text.toByteArray() }
            ui.runOnUiThread { vm.checkBackup(uri) }
        }
        for ((bad, message) in mapOf(
            "hello" to "isn't a Brain Dump backup", good.take(good.length / 2) to "isn't a Brain Dump backup", good.replace("\"Brain Dump\"", "\"Other\"") to "isn't a Brain Dump backup",
            good.replace(Regex("\"version\": \\d+"), "\"version\": 99") to "newer version", good.replace("\"hour\": 16", "\"hour\": 99") to "damaged",
            good.replace("\"text\": \"Dentist\"", "\"text\": \" \"") to "damaged",
        )) {
            check(bad)
            see(message)
            assertEquals(changed, store.data.value)
            ui.runOnUiThread { vm.backup = null }
            ui.waitForIdle()
        }
        check(good)
        see("In it: 2 things, 2 lists and 1 original dump.")
        see("It replaces everything you have now: 1 thing.")
        screenshot("39-load-backup")
        assertEquals(changed, store.data.value)
        tap("Cancel")
        assertEquals(changed, store.data.value)
        check(good)
        see("Replace")
        tap("Replace")
        see("Loaded! You now have 2 things.")
        with(store.data.value) {
            assertEquals(before.saved, saved)
            assertEquals(before.originals, originals)
            assertEquals("half a thought", draft)
            assertEquals(ReminderSettings(10, 7, 0), reminderSettings)
        }
        waitForAlarm(at(15, 50))
        ui.onNodeWithText("Put my old things back").performScrollTo().performClick()
        see("Your old things are back.")
        assertEquals(changed.saved, store.data.value.saved)
    }
}
