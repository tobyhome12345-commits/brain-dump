package app.braindump

import android.content.ClipboardManager
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.core.WhenText
import app.braindump.data.Store
import app.braindump.model.ModelState
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import java.io.File
import java.time.LocalDateTime

/**
 * Drives the real screens with a fake AI and a fake download, and takes the screenshots.
 * The screen is about the size of an S24 Ultra at its default zoom.
 */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-xxhdpi")
abstract class ScreenTest {
    @get:Rule val ui = createEmptyComposeRule()

    protected val file = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "brain-dump.json")
    protected lateinit var store: Store
    protected lateinit var ai: FakeAi
    protected lateinit var models: FakeModels
    protected lateinit var scope: CoroutineScope
    protected var scenario: ActivityScenario<MainActivity>? = null
    protected var onMobileData = false
    protected var now = LocalDateTime.of(2027, 1, 13, 10, 0)

    /** Starts the app from whatever is on disk, like opening it after it was fully closed. */
    protected fun open(model: ModelState = FakeModels.READY, mood: FakeAi.Mood = FakeAi.Mood.GOOD) {
        close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        store = Store(file, scope)
        ai = FakeAi(store).also { it.mood = mood }
        models = FakeModels(model)
        ApplicationProvider.getApplicationContext<BrainDumpApp>().servicesForTest = Services(ApplicationProvider.getApplicationContext(), scope, store, models, ai, clock = { now }) { onMobileData }
        scenario = ActivityScenario.launch(MainActivity::class.java)
        ui.waitForIdle()
    }

    /** A phone with every setting right, so only the tests about settings see warnings. */
    @Before
    fun goodPhone() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        with(context.getSystemService(AudioManager::class.java)) { setStreamVolume(AudioManager.STREAM_NOTIFICATION, getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION), 0) }
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(context.packageName, true)
    }

    @After
    fun close() {
        scenario?.close()
        scenario = null
        if (::scope.isInitialized) scope.cancel()
    }

    protected fun screenshot(name: String) {
        ui.waitForIdle()
        captureScreenRoboImage("build/screenshots/$name.png")
    }

    protected fun saved(on: LocalDateTime = now) = store.data.value.saved.map { item ->
        listOfNotNull(item.text, WhenText.full(item, on.toLocalDate())).joinToString("|")
    }
    protected fun lists() = store.data.value.saved.associate { it.text to it.list }
    protected fun waitForLists() = ui.waitUntil(5_000) { store.data.value.saved.none { it.list == null } }
    protected fun clip() = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        .primaryClip!!.getItemAt(0).text.toString()
    protected fun sortNow() = tap("Sort it")
    protected fun type(text: String) = ui.onNodeWithTag("ramble").performTextReplacement(text)
    protected fun tap(text: String) = ui.onNodeWithText(text).performClick()
    protected fun see(text: String) = ui.waitUntil(5_000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
}
