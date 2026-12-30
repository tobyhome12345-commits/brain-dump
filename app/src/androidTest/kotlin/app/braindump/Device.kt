package app.braindump

import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry

/** Real screenshots of the whole device, saved where CI can fetch them. */
fun deviceScreenshot(name: String) {
    Thread.sleep(700)
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    for (command in listOf("mkdir -p /data/local/tmp/shots", "screencap -p /data/local/tmp/shots/$name.png")) {
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }
    }
}
