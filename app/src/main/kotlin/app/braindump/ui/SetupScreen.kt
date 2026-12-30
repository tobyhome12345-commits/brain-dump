package app.braindump.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.model.DEFAULT_MODEL
import app.braindump.model.ModelState

@Composable
fun SetupScreen(vm: MainViewModel, state: ModelState, modifier: Modifier = Modifier) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.chooseFile(uri)
    }
    var askAboutData by remember { mutableStateOf(false) }
    fun download() = if (vm.onMobileData()) askAboutData = true else vm.download()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Get your AI", fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Quiet("Brain Dump's AI runs on your phone, so your words never leave it. It needs one download first.")
        when (state) {
            is ModelState.Missing -> {
                state.error?.let { ProblemCard(it) }
                Text("Download size: ${size(DEFAULT_MODEL.bytes)}", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Quiet("Use Wi-Fi! This is a big file and could eat up your mobile data.")
                if (state.bytesSoFar > 0) {
                    Progress(state.bytesSoFar, DEFAULT_MODEL.bytes)
                    BigButton("Carry on downloading", ::download)
                } else {
                    BigButton("Download the AI", ::download)
                }
                SecondButton("Choose model file", { picker.launch(arrayOf("*/*")) })
                Quiet("Backup plan: if the download won't work, pick a .litertlm file that's already on your phone.")
            }
            is ModelState.Downloading -> {
                KeepScreenOn()
                Text("Downloading…", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Progress(state.bytes, DEFAULT_MODEL.bytes)
                Quiet("Keep the app open and stay on Wi-Fi. If it stops, it can carry on from the same place.")
                SecondButton("Pause", vm::stopDownload)
            }
            is ModelState.Checking -> {
                KeepScreenOn()
                Text("Checking the file…", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(Modifier.fillMaxWidth().height(10.dp))
            }
            is ModelState.Copying -> {
                KeepScreenOn()
                Text("Copying your model file…", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                if (state.total != null) Progress(state.bytes, state.total) else Quiet(size(state.bytes))
                SecondButton("Cancel", vm::stopDownload)
            }
            is ModelState.Ready -> Unit
        }
    }

    if (askAboutData) {
        AlertDialog(
            onDismissRequest = { askAboutData = false },
            title = { Text("You're not on Wi-Fi") },
            text = { Text("This would use about ${size(DEFAULT_MODEL.bytes)} of your mobile data.") },
            confirmButton = { TextButton({ askAboutData = false }) { Text("Wait for Wi-Fi") } },
            dismissButton = { TextButton({ askAboutData = false; vm.download() }) { Text("Download anyway") } },
        )
    }
}

@Composable
private fun Progress(bytes: Long, total: Long) {
    val fraction = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator({ fraction }, Modifier.fillMaxWidth().height(10.dp))
    Quiet("${size(bytes)} of ${size(total)} (${(fraction * 100).toInt()}%)")
}

private fun size(bytes: Long) = "${bytes / 1_000_000} MB"
