package app.braindump

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.core.Category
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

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

    private val ramble = "um hi so much to do. finish my maths homework, text sam back about the weekend, " +
        "what if i made a comic about a time travelling hamster, dentist is tuesday at 4:15"

    /** Starts the app from whatever is on disk, like opening it after it was fully closed. */
    private fun open(model: ModelState = FakeModels.READY, mood: FakeAi.Mood = FakeAi.Mood.GOOD) {
        close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        store = Store(file, scope)
        ai = FakeAi(store).also { it.mood = mood }
        models = FakeModels(model)
        ApplicationProvider.getApplicationContext<BrainDumpApp>().servicesForTest = Services(store, models, ai) { onMobileData }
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

    private fun type(text: String) = ui.onNodeWithTag("ramble").performTextReplacement(text)
    private fun tap(text: String) = ui.onNodeWithText(text).performClick()
    private fun see(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun scrollTo(text: String) = ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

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
    fun `type, sort, edit, move, delete, save, tick, reopen`() {
        open()
        screenshot("04-empty")
        type(ramble)
        screenshot("05-typed")
        tap("Sort it")
        see("Check it over")
        see("Finish my maths homework")
        screenshot("06-review")

        ui.onNode(hasContentDescription("Edit item") and hasText("Text sam back about the weekend")).performTextReplacement("Text Sam back")
        ui.onAllNodesWithText("Move")[0].performClick()
        screenshot("07-move-menu")
        tap("To Reminders")
        ui.onNode(hasScrollToNodeAction()).performScrollToNode(hasContentDescription("Delete What if i made a comic about a time travelling hamster"))
        ui.onNodeWithContentDescription("Delete What if i made a comic about a time travelling hamster").performClick()
        scrollTo("um hi so much to do")
        screenshot("08-left-out")
        tap("Add")
        tap("Save")

        see("Saved")
        ui.waitForIdle()
        val saved = store.data.value.saved
        assertEquals(
            setOf(
                Category.TODO to "Text Sam back",
                Category.TODO to "Um hi so much to do",
                Category.REMINDER to "Finish my maths homework",
                Category.REMINDER to "Dentist is tuesday at 4:15",
            ),
            saved.map { it.category to it.text }.toSet(),
        )
        assertEquals(ramble, store.data.value.originals.single().text)
        assertEquals("", store.data.value.draft)
        ui.onNode(isToggleable() and hasText("Text Sam back")).assertIsOff().performClick().assertIsOn()
        screenshot("09-saved")

        open()
        tap("Saved lists")
        ui.onNode(isToggleable() and hasText("Text Sam back")).assertIsOn()
        ui.onNodeWithContentDescription("Delete Text Sam back").performClick()
        ui.waitForIdle()
        open()
        assertEquals(3, store.data.value.saved.size)
        assertTrue(store.data.value.saved.none { it.text == "Text Sam back" })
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
        ui.waitUntil(20_000) { store.data.value.review != null }
        assertEquals(400, store.data.value.review!!.items.size)
        assertTrue(ai.calls > 3)
        assertEquals(long, store.data.value.review!!.original)
    }

    @Test
    fun `a broken reply is retried once, then shows an error and keeps the text`() {
        open(mood = FakeAi.Mood.BROKEN)
        type(ramble)
        tap("Sort it")
        see("Your words are safe")
        assertEquals(2, ai.calls)
        assertNull(store.data.value.review)
        screenshot("10-ai-error")
        open()
        ui.onNodeWithText(ramble).assertExists()
        ui.onNodeWithContentDescription("Debug").performClick()
        see("rejected twice")
        screenshot("11-debug")
        tap("Copy error")
        see("Copied!")
        val clip = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
            .primaryClip!!.getItemAt(0).text.toString()
        for (part in listOf("Qwen3-1.7B-int4", "Running on: GPU", "Load time: 4.2 seconds", "Sorting time: Not yet", "rejected twice")) {
            assertTrue("$part missing from:\n$clip", part in clip)
        }
    }

    @Test
    fun `one broken reply is fixed by the retry`() {
        open(mood = FakeAi.Mood.BROKEN_ONCE)
        type(ramble)
        tap("Sort it")
        see("Check it over")
        assertEquals(2, ai.calls)
    }

    @Test
    fun `made-up items never reach the lists`() {
        open(mood = FakeAi.Mood.MAKES_THINGS_UP)
        type(ramble)
        tap("Sort it")
        see("Your words are safe")
        assertNull(store.data.value.review)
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
        captureScreenRoboImage("build/screenshots/12-sorting.png")
        ui.onNodeWithText("Cancel").performClick()
        ui.mainClock.autoAdvance = true
        ui.waitUntil(5_000) { ai.stopped }
        ui.onNodeWithText("Sort it").assertExists()
        ui.onNodeWithText(ramble).assertExists()
        assertNull(store.data.value.review)
    }

    @Test
    fun `unsaved text and unsaved lists survive the app closing`() {
        open()
        type("half a thought about")
        open()
        ui.onNodeWithText("half a thought about").assertExists()
        type(ramble)
        tap("Sort it")
        see("Check it over")
        ui.onNode(hasContentDescription("Edit item") and hasText("Finish my maths homework")).performTextInput("!")
        val items = store.data.value.review!!.items
        open()
        see("Check it over")
        assertEquals(items, store.data.value.review!!.items)
        tap("Go back")
        ui.onAllNodesWithText("Go back")[1].performClick()
        ui.onNodeWithText(ramble).assertExists()
    }

    @Test
    fun `saved lists still open when there is no model`() {
        open()
        type("buy milk")
        tap("Sort it")
        see("Check it over")
        tap("Save")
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
