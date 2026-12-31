package app.braindump

import android.util.Log
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.braindump.core.AiCaseRunner
import app.braindump.core.ClockTime
import app.braindump.model.ModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * No fakes: downloads the real model inside the app, pauses, resumes, then moves a dentist visit.
 * Slow (about 1 GB), so CI only runs it when asked. An emulator is not a phone: it has no real GPU.
 */
@RunWith(AndroidJUnit4::class)
class RealAiTest {
    @get:Rule val ui = createEmptyComposeRule()

    private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as BrainDumpApp

    private fun visible(text: String) = ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(minutes: Int, what: () -> Boolean) = ui.waitUntil(minutes * 60_000L, what)

    private fun startDownload(button: String) {
        ui.onNodeWithText(button).performClick()
        ui.waitForIdle()
        if (visible("Download anyway")) ui.onNodeWithText("Download anyway").performClick()
    }

    @Test
    fun downloadPauseResumeSortAndUpdate() {
        val services = app.services
        fun state() = services.models.state.value
        ActivityScenario.launch(MainActivity::class.java).use {
            deviceScreenshot("real-1-setup")
            startDownload("Download the AI")
            waitFor(5) { ((state() as? ModelState.Downloading)?.bytes ?: 0) > 100_000_000 }
            deviceScreenshot("real-2-downloading")
            ui.onNodeWithText("Pause").performClick()
            waitFor(1) { visible("Carry on downloading") }
            assertTrue((state() as ModelState.Missing).bytesSoFar > 100_000_000)

            startDownload("Carry on downloading")
            waitFor(15) { state() is ModelState.Ready || (state() as? ModelState.Missing)?.error != null }
            assertTrue("Download ended as ${state()}", state() is ModelState.Ready)

            fun dump(text: String, name: String) {
                ui.onNodeWithTag("ramble").performTextInput(text)
                ui.onNodeWithText("Sort it").performClick()
                waitFor(20) { services.store.data.value.draft.isEmpty() || visible("Your words are safe") }
                ui.waitForIdle()
                deviceScreenshot(name)
                services.store.data.value.saved.forEach { Log.i("RealAiTest", "AFTER $name: ${AiCaseRunner.show(it)} $it") }
            }
            dump("Dentist 6:30 later today", "real-3-added")
            dump("No dentist today, moved to tomorrow", "real-4-updated")

            waitFor(10) { services.store.data.value.saved.none { it.list == null } }
            Log.i("RealAiTest", "LISTS ${services.store.data.value.saved.map { it.text to it.list }}")
            ui.onNodeWithText("Saved lists").performClick()
            deviceScreenshot("real-6-lists")
            val data = services.store.data.value
            Log.i("RealAiTest", "DEBUG ${data.debug}")
            val item = data.saved.single()
            assertEquals("Dentist", item.text)
            assertEquals(LocalDate.now().plusDays(1), item.date)
            assertEquals(ClockTime(6, 30, false), item.time)
            ui.onNodeWithContentDescription("Debug").performClick()
            deviceScreenshot("real-5-debug")
        }
    }
}
