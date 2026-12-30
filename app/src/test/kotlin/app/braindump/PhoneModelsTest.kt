package app.braindump

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.braindump.core.RemoteModel
import app.braindump.model.ModelState
import app.braindump.model.PhoneModels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The real download and "Choose model file" code, pointed at tiny files. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [36])
class PhoneModelsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val errors = mutableListOf<String>()

    // Nothing listens on port 9, so every download attempt is refused.
    private val dead = RemoteModel("Test", "http://127.0.0.1:9/model", 1000, "00")
    private fun models() = PhoneModels(context, CoroutineScope(Dispatchers.Default + Job()), { errors += it }, dead)

    private fun PhoneModels.waitFor(what: (ModelState) -> Boolean) {
        val end = System.currentTimeMillis() + 25_000
        while (!what(state.value)) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue("Stuck at ${state.value}", System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
    }

    private fun fileWith(name: String, text: String) = Uri.fromFile(File(context.cacheDir, name).apply { writeText(text) })

    @Test
    fun `a failed download gives a clear message and logs the error`() {
        val models = models()
        models.download()
        models.waitFor { it is ModelState.Missing && it.error != null }
        assertTrue("Wi-Fi" in (models.state.value as ModelState.Missing).error!!)
        assertTrue("ConnectException" in errors.single())
    }

    @Test
    fun `a chosen model file is copied in and found again next time`() {
        val models = models()
        models.chooseFile(fileWith("picked.litertlm", "LITERTLM and the rest of the model"))
        models.waitFor { it is ModelState.Ready }
        val again = models().state.value as ModelState.Ready
        assertEquals("LITERTLM and the rest of the model", again.model.file.readText())
        models.remove()
        assertEquals(ModelState.Missing(), models.state.value)
    }

    @Test
    fun `a file that is not a model is refused and cleaned up`() {
        val models = models()
        models.chooseFile(fileWith("holiday.jpg", "not a model"))
        models.waitFor { it is ModelState.Missing && it.error != null }
        assertTrue(".litertlm" in (models.state.value as ModelState.Missing).error!!)
        assertEquals(0, File(context.filesDir, "models").list()!!.size)
    }
}
