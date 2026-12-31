package app.braindump

import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.braindump.data.Store
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The main journey on a real Android system, with the fake AI. */
@RunWith(AndroidJUnit4::class)
class EmulatorTest {
    @get:Rule val ui = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BrainDumpApp
    private val file = File(app.cacheDir, "emulator-test.json").apply { delete() }

    private fun open(): Pair<ActivityScenario<MainActivity>, Store> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val store = Store(file, scope)
        app.servicesForTest = Services(app, scope, store, FakeModels(), FakeAi(store)) { false }
        return ActivityScenario.launch(MainActivity::class.java) to store
    }

    private fun see(text: String) = ui.waitUntil(20_000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun typeSortUpdateReopen() {
        val (first, _) = open()
        ui.onNodeWithTag("ramble").performClick()
        ui.onNodeWithTag("ramble").performTextInput("buy milk, maybe i could learn to juggle, dentist is tuesday at 4:15")
        ui.waitForIdle()
        deviceScreenshot("emulator-1-typing")
        ui.onNodeWithText("Sort it").performClick()
        see("Added to Shopping: Buy milk")
        deviceScreenshot("emulator-2-added")
        ui.onNodeWithTag("ramble").performTextInput("dentist moved to tomorrow")
        ui.onNodeWithText("Sort it").performClick()
        see("Updated: Dentist, tomorrow 4:15")
        deviceScreenshot("emulator-3-updated")
        ui.onNodeWithText("Saved lists").performClick()
        see("Buy milk")
        deviceScreenshot("emulator-4-saved")
        ui.onNodeWithText("Dentist").performClick()
        ui.waitForIdle()
        deviceScreenshot("emulator-5-edit")
        ui.onNodeWithText("Cancel").performClick()
        first.close()

        val (second, store) = open()
        assertEquals(3, store.data.value.saved.size)
        ui.onNodeWithText("Saved lists").performClick()
        see("Tomorrow 4:15")
        second.close()
        app.servicesForTest = null
    }

    /** Proves the AI library's native code is in the APK and loads, without needing a model. */
    @Test
    fun aiLibraryLoads() {
        val notAModel = File(app.cacheDir, "bad.litertlm").apply { writeText("LITERTLM nope") }
        assertThrows(Exception::class.java) {
            Engine(EngineConfig(modelPath = notAModel.path, backend = Backend.CPU())).use { it.initialize() }
        }
    }
}
