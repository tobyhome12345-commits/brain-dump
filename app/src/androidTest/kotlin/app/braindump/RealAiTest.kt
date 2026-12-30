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
import app.braindump.model.ModelState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * No fakes: downloads the real model inside the app, pauses, resumes, then sorts a ramble.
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
    fun downloadPauseResumeAndSort() {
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

            val ramble = "um ok so finish my maths homework before thursday, what if i made a comic about a hamster, " +
                "dentist is tuesday at 4:15, need to charge my headphones"
            ui.onNodeWithTag("ramble").performTextInput(ramble)
            ui.onNodeWithText("Sort it").performClick()
            waitFor(20) { visible("Check it over") || visible("Your words are safe") }
            deviceScreenshot("real-3-sorted")

            val data = services.store.data.value
            Log.i("RealAiTest", "DEBUG ${data.debug}")
            data.review?.items?.forEach { Log.i("RealAiTest", "ITEM ${it.category}: ${it.text}") }
            Log.i("RealAiTest", "LEFT OUT ${data.review?.leftOut}")
            ui.onNodeWithContentDescription("Debug").performClick()
            deviceScreenshot("real-4-debug")
            assertNotNull("The real AI did not produce lists: ${data.debug.lastError}", data.review)
            assertEquals(ramble, data.review!!.original)
        }
    }
}
