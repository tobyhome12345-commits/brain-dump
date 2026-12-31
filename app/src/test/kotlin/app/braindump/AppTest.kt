package app.braindump

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.core.WhenText
import app.braindump.data.DebugInfo
import app.braindump.data.Store
import app.braindump.model.ModelState
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Drives the real screens with a fake AI and a fake download, and takes the screenshots.
 * The screen is about the size of an S24 Ultra at its default zoom.
 */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xxhdpi")
class AppTest {
    @get:Rule val ui = createEmptyComposeRule()

    private val file = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "brain-dump.json")
    private lateinit var store: Store
    private lateinit var ai: FakeAi
    private lateinit var models: FakeModels
    private lateinit var scope: CoroutineScope
    private var scenario: ActivityScenario<MainActivity>? = null
    private var onMobileData = false
    private var now = LocalDateTime.of(2027, 1, 13, 10, 0)

    private val ramble = "um hi so much to do. finish my maths homework, text sam back about the weekend, " +
        "what if i made a comic about a time travelling hamster, dentist is tuesday at 4:15"

    /** Starts the app from whatever is on disk, like opening it after it was fully closed. */
    private fun open(model: ModelState = FakeModels.READY, mood: FakeAi.Mood = FakeAi.Mood.GOOD) {
        close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        store = Store(file, scope)
        ai = FakeAi(store).also { it.mood = mood }
        models = FakeModels(model)
        ApplicationProvider.getApplicationContext<BrainDumpApp>().servicesForTest = Services(store, models, ai, clock = { now }) { onMobileData }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        ui.waitForIdle()
    }

    @After
    fun close() {
        scenario?.close()
        scenario = null
        if (::scope.isInitialized) scope.cancel()
    }

    private fun screenshot(name: String) {
        ui.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    private fun saved(on: LocalDateTime = now) = store.data.value.saved.map { item ->
        listOfNotNull(item.text, WhenText.full(item, on.toLocalDate())).joinToString("|")
    }
    private fun lists() = store.data.value.saved.associate { it.text to it.list }
    private fun waitForLists() = ui.waitUntil(5_000) { store.data.value.saved.none { it.list == null } }
    private fun clip() = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        .primaryClip!!.getItemAt(0).text.toString()
    private fun sortNow() = tap("Sort it")
    private fun type(text: String) = ui.onNodeWithTag("ramble").performTextReplacement(text)
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun see(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun `first launch shows size, Wi-Fi warning, progress and pause`() {
        open(ModelState.Missing())
        see("977 MB")
        see("Use Wi-Fi")
        screenshot("01-setup")
        tap("Download the AI")
        see("312 MB of 977 MB")
        screenshot("02-downloading")
        tap("Pause")
        see("Carry on downloading")
    }

    @Test
    fun `a failed download explains itself and can carry on`() {
        open(ModelState.Missing(312_000_000, "The internet connection dropped. Check your Wi-Fi, then carry on."))
        screenshot("03-download-failed")
        tap("Carry on downloading")
        assertEquals(1, models.downloads)
    }

    @Test
    fun `mobile data asks first`() {
        onMobileData = true
        open(ModelState.Missing())
        tap("Download the AI")
        see("You're not on Wi-Fi")
        assertEquals(0, models.downloads)
        tap("Wait for Wi-Fi")
        assertEquals(0, models.downloads)
        tap("Download the AI")
        tap("Download anyway")
        assertEquals(1, models.downloads)
    }

    @Test
    fun `sort saves straight away and shows what it did`() {
        open()
        screenshot("04-empty")
        type(ramble)
        screenshot("05-typed")
        sortNow()
        see("Added to School: Finish my maths homework")
        screenshot("06-sorted-and-saved")
        assertEquals(ramble, store.data.value.originals.single().text)
        assertEquals("", store.data.value.draft)
        assertEquals(
            listOf("Finish my maths homework", "Text sam back about the weekend", "What if i made a comic about a time travelling hamster", "Dentist|Tue 19 Jan 4:15"),
            saved(),
        )
        ui.onNodeWithText("Add").performScrollTo().performClick()
        assertEquals("Um hi so much to do", saved().last())
        tap("Saved lists")
        screenshot("07-saved")
        ui.onNode(isToggleable() and hasContentDescription("Done: Finish my maths homework")).assertIsOff().performClick().assertIsOn()
        ui.onNodeWithContentDescription("Delete Um hi so much to do").performClick()

        open()
        tap("Saved lists")
        ui.onNode(isToggleable() and hasContentDescription("Done: Finish my maths homework")).assertIsOn()
        assertEquals(4, saved().size)
    }

    @Test
    fun `the dentist bug - moving something leaves one reminder, and undo is exact`() {
        open()
        type("Dentist 6:30 later today")
        sortNow()
        see("Added to Health: Dentist, today 6:30")
        val before = store.data.value
        type("No dentist today, moved to tomorrow")
        sortNow()
        see("Updated: Dentist, tomorrow 6:30")
        screenshot("08-updated-with-undo")
        assertEquals(listOf("Dentist|Tomorrow 6:30"), saved())

        tap("Undo")
        ui.waitForIdle()
        assertEquals(before.saved, store.data.value.saved)
        assertEquals(before.originals, store.data.value.originals)
        ui.onNodeWithText("No dentist today, moved to tomorrow").assertExists()
        ui.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun `undo brings back something that was removed`() {
        open()
        type("dentist friday")
        sortNow()
        see("Added")
        val before = store.data.value.saved
        type("dentist cancelled")
        sortNow()
        see("Removed: Dentist")
        assertEquals(emptyList<String>(), saved())
        tap("Undo")
        ui.waitForIdle()
        assertEquals(before, store.data.value.saved)
    }

    @Test
    fun `undo goes away after 8 seconds, but not before`() {
        open()
        type("buy milk")
        sortNow()
        see("Added to Shopping: Buy milk")
        ShadowLooper.idleMainLooper(7, TimeUnit.SECONDS)
        ui.onNodeWithText("Undo").assertExists()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        ui.waitForIdle()
        ui.onNodeWithText("Undo").assertDoesNotExist()
        assertEquals(listOf("Buy milk"), saved())
    }

    @Test
    fun `undo is not offered after a change by hand`() {
        open()
        type("buy milk")
        sortNow()
        see("Undo")
        tap("Saved lists")
        ui.onNodeWithContentDescription("Delete Buy milk").performClick()
        tap("Dump")
        ui.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test
    fun `tap an item to edit its words, date, time and list`() {
        open()
        type("dentist 6:30 tomorrow, buy milk")
        sortNow()
        see("Added")
        tap("Saved lists")
        tap("am or pm?")
        screenshot("09-am-or-pm")
        tap("6:30 pm")
        ui.waitForIdle()
        assertEquals(listOf("Dentist|Tomorrow 6:30 pm", "Buy milk"), saved())

        tap("Dentist")
        ui.onNodeWithTag("edit-text").performTextReplacement("Dentist with Dr Patel")
        screenshot("10-edit")
        ui.onNodeWithTag("edit-list").assertTextContains("Health")
        tap("Date: Tomorrow")
        screenshot("11-pick-date")
        tap("Use this date")
        tap("Time: 6:30 pm")
        screenshot("12-pick-time")
        tap("Use this time")
        tap("Save")
        ui.waitForIdle()
        assertEquals("Dentist with Dr Patel|Tomorrow 6:30 pm", saved().first())

        tap("Dentist with Dr Patel")
        tap("Add an end time")
        tap("Use this time")
        see("Until: 6:30 pm")
        tap("Clear end time")
        tap("Clear date")
        tap("Clear time")
        ui.onNodeWithTag("edit-list").performTextReplacement("Teeth")
        tap("Save")
        ui.waitForIdle()
        assertEquals("Dentist with Dr Patel", saved().first())
        assertEquals("Teeth", lists()["Dentist with Dr Patel"])

        tap("Dentist with Dr Patel")
        ui.onNodeWithTag("edit-list").performTextReplacement("")
        tap("Save")
        ui.waitUntil(5_000) { lists()["Dentist with Dr Patel"] == "Health" }

        tap("Buy milk")
        ui.onNodeWithTag("edit-text").performTextReplacement("Something else")
        tap("Cancel")
        assertEquals("Buy milk", saved().last())
    }

    @Test
    fun `a start and an end both show, and can be edited`() {
        open()
        type("learn a new skill tomorrow 5am to 10am, swim from 5 to 7 tomorrow")
        sortNow()
        see("Added")
        tap("Saved lists")
        see("Tomorrow 5:00 am to 10:00 am")
        see("Tomorrow 5:00 to 7:00")
        screenshot("23-start-and-end")
        tap("am or pm?")
        tap("5:00 pm to 7:00 pm")
        see("Tomorrow 5:00 pm to 7:00 pm")
        tap("Tomorrow 5:00 am to 10:00 am")
        see("Until: 10:00 am")
        screenshot("24-edit-end")
        tap("Clear end time")
        tap("Save")
        see("Tomorrow 5:00 am")
    }

    @Test
    fun `each list is soonest first and today moves on at midnight`() {
        open()
        type("swim friday, judo tomorrow, swim gala today")
        sortNow()
        see("Added")
        tap("Saved lists")
        fun top(text: String) = ui.onNodeWithText(text).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("Swim gala") < top("Judo") && top("Judo") < top("Swim"))
        see("Tomorrow")
        now = now.plusDays(1)
        ApplicationProvider.getApplicationContext<Context>().sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
        ShadowLooper.idleMainLooper()
        ui.waitForIdle()
        see("Yesterday")
        assertTrue(ui.onAllNodesWithText("Tomorrow").fetchSemanticsNodes().size == 1)
    }

    /** Exactly what version 1.0 wrote: items without dates, original dumps with the time they were saved. */
    @Test
    fun `version 1_0 data is kept and gets real dates`() {
        val monday = LocalDateTime.of(2027, 1, 11, 18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        file.writeText(
            """{"draft":"half a thought","saved":[
              {"category":"REMINDER","text":"Dentist 6:30 later today","id":"a"},
              {"category":"REMINDER","text":"No dentist today","id":"b"},
              {"category":"REMINDER","text":"Moved to tomorrow","id":"c"},
              {"category":"TODO","text":"Hand in form by friday","id":"d"},
              {"category":"TODO","text":"Buy milk","done":true,"id":"e"},
              {"category":"IDEA","text":"Comic about a hamster","id":"f"},
              {"category":"REMINDER","text":"Vet on friday","id":"g"}],
              "originals":[{"text":"Dentist 6:30 later today","savedAt":$monday,"id":"o1"},
              {"text":"No dentist today, moved to tomorrow","savedAt":$monday,"id":"o2"},
              {"text":"hand in form by friday, buy milk, comic about a hamster","savedAt":$monday,"id":"o3"}],
              "debug":{"backend":"CPU","loadMs":1300,"useCpu":true}}""",
        )
        open()
        assertEquals(
            listOf(
                "Dentist|Mon 11 Jan 6:30", "No dentist today", "Moved to tomorrow", "Hand in form|By Fri 15 Jan",
                "Buy milk", "Comic about a hamster", "Vet on friday",
            ),
            saved(now.plusDays(100)),
        )
        val data = store.data.value
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g"), data.saved.map { it.id })
        assertTrue(data.saved[4].done && data.debug.useCpu)
        assertEquals("half a thought", data.draft)
        assertEquals(3, data.originals.size)
        assertTrue(File(file.path + ".v1-backup").readText().contains("Dentist 6:30 later today"))
        waitForLists()
        val filed = store.data.value.saved
        tap("Saved lists")
        screenshot("13-after-update-from-1.0")
        store.writeNow()
        open()
        assertEquals(filed, store.data.value.saved)
    }

    /** The kind of file version 1.1 wrote. The day is made up. */
    @Test
    fun `version 1_1 data loses the built-in lists and the birthday repeats`() {
        now = LocalDateTime.of(2026, 9, 8, 20, 0)
        val savedAt = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val birthday = "Every year on this day for the next 5 years is my birthdays"
        file.writeText(
            """{"version":2,"saved":[
              {"category":"TODO","text":"$birthday","id":"a","changedAt":4},
              {"category":"REMINDER","text":"Dentist","id":"b","date":"2026-09-09","time":{"hour":20,"minute":0,"sure":true},"changedAt":3},
              {"category":"REMINDER","text":"Take out the bins","id":"c","date":"2026-09-08","part":"night","changedAt":2},
              {"category":"IDEA","text":"Comic about a hamster","id":"d"},
              {"category":"TODO","text":"Buy milk","done":true,"id":"e"}],
              "originals":[{"text":"$birthday","savedAt":$savedAt,"id":"o1"}]}""",
        )
        open()
        waitForLists()
        assertEquals(
            listOf("My birthdays|Today, every year until 2031", "Dentist|Tomorrow 8:00 pm", "Take out the bins|Tonight", "Comic about a hamster", "Buy milk"),
            saved(),
        )
        assertEquals(listOf("Birthdays", "Health", "Chores", "Making things", "Shopping"), lists().values.toList())
        assertTrue(File(file.path + ".v2-backup").readText().contains(birthday))
        tap("Saved lists")
        see("Today, every year until 2031")
        for (old in listOf("To-dos", "Ideas", "Reminders")) ui.onNodeWithText(old).assertDoesNotExist()
        // A birthday isn't a job.
        ui.onNode(isToggleable() and hasContentDescription("Done: My birthdays")).assertDoesNotExist()
        screenshot("20-after-update-from-1.1")
        tap("My birthdays")
        see("Repeats every year until 2031")
        screenshot("21-edit-repeat")
        tap("Stop repeating")
        tap("Save")
        ui.waitForIdle()
        assertEquals("My birthdays|Today", saved().first())
        assertEquals(1, store.data.value.originals.size)
    }

    @Test
    fun `there are no lists until the AI makes some, and empty ones disappear`() {
        open()
        tap("Saved lists")
        see("Nothing saved yet")
        screenshot("22-no-lists-yet")
        tap("Dump")
        type("buy milk, vet friday")
        sortNow()
        see("Added to Health: Vet")
        tap("Saved lists")
        ui.onNodeWithText("Shopping").assertExists()
        tap("Vet")
        ui.onNodeWithTag("edit-list").performTextReplacement(" shopping ")
        tap("Save")
        ui.waitForIdle()
        assertEquals("Shopping", lists()["Vet"])
        ui.onNodeWithContentDescription("Delete Buy milk").performClick()
        ui.onNodeWithContentDescription("Delete Vet").performClick()
        ui.onNodeWithText("Shopping").assertDoesNotExist()
    }

    @Test
    fun `things are saved even if the lists fail, and get one next time`() {
        open()
        ai.listsBroken = true
        type("buy milk")
        sortNow()
        see("Added: Buy milk")
        ui.waitForIdle()
        tap("Saved lists")
        ui.onNodeWithText("Buy milk").assertExists()
        assertEquals(mapOf<String, String?>("Buy milk" to null), lists())
        open()
        waitForLists()
        assertEquals("Shopping", lists()["Buy milk"])
    }

    @Test
    fun `ticking a repeating thing moves it to the next time`() {
        open()
        type("swim every friday at 5pm")
        sortNow()
        see("Added to Sport: Swim, Fri 15 Jan 5:00 pm, every Friday")
        tap("Saved lists")
        ui.onNode(isToggleable()).performClick().assertIsOff()
        assertEquals(listOf("Swim|Fri 22 Jan 5:00 pm, every Friday"), saved())
    }

    @Test
    fun `items waiting in version 1_0's check screen are saved, not lost`() {
        file.writeText(
            """{"draft":"buy milk","review":{"original":"buy milk","items":[{"category":"TODO","text":"Buy oat milk","id":"x"}],"leftOut":["um"]}}""",
        )
        open()
        assertEquals(listOf("Buy oat milk"), saved())
        assertEquals("buy milk", store.data.value.originals.single().text)
        assertEquals("", store.data.value.draft)
    }

    @Test
    fun `AI tests run from the debug screen and never touch saved items`() {
        open()
        type("buy milk")
        sortNow()
        see("Added")
        val before = store.data.value.copy(debug = DebugInfo())
        ui.onNodeWithContentDescription("Debug").performClick()
        ui.onNodeWithText("Run AI tests").performScrollTo()
        screenshot("14-debug")
        tap("Run AI tests")
        see("11 of 11 passed")
        ui.onNodeWithText("11 of 11 passed").performScrollTo()
        screenshot("15-ai-tests")
        ui.onNodeWithText("Copy test results").performScrollTo().performClick()
        assertTrue("11 of 11 passed" in clip() && "PASS: Dentist moved" in clip() && "\"do\":\"UPDATE\"" in clip())
        assertEquals(before, store.data.value.copy(debug = DebugInfo()))

        ai.mood = FakeAi.Mood.BROKEN
        ai.listsBroken = true
        ui.onNodeWithText("Run AI tests again").performScrollTo().performClick()
        see("0 of 11 passed")
        ui.onNodeWithText("0 of 11 passed").performScrollTo()
        screenshot("16-ai-tests-failing")
        assertEquals(before, store.data.value.copy(debug = DebugInfo()))
    }

    @Test
    fun `AI tests can be stopped`() {
        open(mood = FakeAi.Mood.NEVER_FINISHES)
        ui.onNodeWithContentDescription("Debug").performClick()
        see("Run AI tests")
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Run AI tests").performScrollTo().performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.waitUntil(5_000) { ai.calls == 1 }
        ui.mainClock.advanceTimeBy(500)
        ui.onNodeWithText("Stop tests").performScrollTo().performClick()
        ui.mainClock.autoAdvance = true
        ui.waitUntil(5_000) { ai.stopped }
        see("Stopped before the end")
    }

    @Test
    fun `an empty box gets a friendly message and no AI call`() {
        open()
        type("   \n ")
        tap("Sort it")
        see("Type something first")
        assertEquals(0, ai.calls)
    }

    @Test
    fun `a very long ramble is sorted in parts`() {
        open()
        val long = (1..400).joinToString(" ") { "wash plate$it." }
        type(long)
        tap("Sort it")
        ui.waitUntil(20_000) { store.data.value.saved.isNotEmpty() }
        assertEquals(400, store.data.value.saved.size)
        assertTrue(ai.calls > 3)
        assertEquals(long, store.data.value.originals.single().text)
    }

    @Test
    fun `a broken reply is retried once, then shows an error and keeps the text`() {
        open(mood = FakeAi.Mood.BROKEN)
        type(ramble)
        tap("Sort it")
        see("Your words are safe")
        // Twice for all of it, then twice for each of its two sentences.
        assertEquals(6, ai.calls)
        assertEquals(emptyList<String>(), saved())
        screenshot("17-ai-error")
        open()
        ui.onNodeWithText(ramble).assertExists()
        ui.onNodeWithContentDescription("Debug").performClick()
        see("rejected twice")
        screenshot("18-debug-error")
        tap("Copy error")
        see("Copied!")
        val clip = clip()
        for (part in listOf("Qwen3-1.7B-int4", "Running on: GPU", "Load time: 4.2 seconds", "Sorting time: Not yet", "rejected twice")) {
            assertTrue("$part missing from:\n$clip", part in clip)
        }
    }

    @Test
    fun `one broken reply is fixed by the retry`() {
        open(mood = FakeAi.Mood.BROKEN_ONCE)
        type("finish my maths homework")
        tap("Sort it")
        see("Added to School: Finish my maths homework")
        assertEquals(2, ai.calls)
    }

    @Test
    fun `made-up items never reach the lists`() {
        open(mood = FakeAi.Mood.MAKES_THINGS_UP)
        type(ramble)
        tap("Sort it")
        see("Your words are safe")
        assertEquals(emptyList<String>(), saved())
        assertTrue("elephant" in store.data.value.debug.lastError!!)
    }

    @Test
    fun `an AI crash shows an error and keeps the text`() {
        open(mood = FakeAi.Mood.CRASHES)
        type(ramble)
        tap("Sort it")
        see("The AI hit a problem")
        assertEquals(ramble, store.data.value.draft)
    }

    @Test
    fun `cancel stops the AI and keeps the text`() {
        open(mood = FakeAi.Mood.NEVER_FINISHES)
        type(ramble)
        ui.mainClock.autoAdvance = false
        ui.onNodeWithText("Sort it").performClick()
        ui.mainClock.advanceTimeBy(500)
        ui.waitUntil(5_000) { ai.calls == 1 }
        ui.mainClock.advanceTimeBy(500)
        captureScreenRoboImage("build/screenshots/19-sorting.png")
        ui.onNodeWithText("Cancel").performClick()
        ui.mainClock.autoAdvance = true
        ui.waitUntil(5_000) { ai.stopped }
        ui.onNodeWithText("Sort it").assertExists()
        ui.onNodeWithText(ramble).assertExists()
        assertEquals(emptyList<String>(), saved())
    }

    @Test
    fun `half typed text survives the app closing`() {
        open()
        type("half a thought about")
        open()
        ui.onNodeWithText("half a thought about").assertExists()
    }

    @Test
    fun `saved lists still open when there is no model`() {
        open()
        type("buy milk")
        tap("Sort it")
        see("Added")
        open(ModelState.Missing())
        tap("Saved lists")
        see("Buy milk")
    }

    @Test
    fun `an unreadable data file is kept, not overwritten`() {
        file.writeText("{ this is not json, but my words are in here")
        open()
        val copies = file.parentFile!!.listFiles()!!.filter { "unreadable" in it.name }
        assertEquals("{ this is not json, but my words are in here", copies.single().readText())
        assertNotNull(store.data.value.debug.lastError)
    }
}
