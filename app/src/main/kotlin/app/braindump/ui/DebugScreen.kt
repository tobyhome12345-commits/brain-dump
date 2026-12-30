package app.braindump.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.data.DebugInfo
import app.braindump.model.ModelState
import app.braindump.seconds

@Composable
fun DebugScreen(vm: MainViewModel, info: DebugInfo, model: ModelState, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Fact("Model", (model as? ModelState.Ready)?.model?.name ?: "No model installed")
                Fact("Running on", info.backend ?: "Not loaded")
                Fact("Load time", seconds(info.loadMs))
                Fact("Sorting time", seconds(info.sortMs))
                Fact("Last error", info.lastError ?: "None")
            }
        }
        BigButton(if (copied) "Copied!" else "Copy error", {
            context.getSystemService(ClipboardManager::class.java)
                .setPrimaryClip(ClipData.newPlainText("Brain Dump debug info", vm.debugReport()))
            copied = true
        })
        Quiet("Copies everything above. An error can include some of your words, so check before you share it.")
        if (model is ModelState.Ready) {
            SecondButton(if (info.useCpu) "Use GPU" else "Use CPU instead", vm::switchProcessor)
            SecondButton("Remove model", { confirmRemove = true })
        }
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove the AI model?") },
            text = { Text("You'll need to download it again, or choose another model file, before you can sort. Your saved lists stay.") },
            confirmButton = { TextButton({ confirmRemove = false; vm.removeModel() }) { Text("Remove") } },
            dismissButton = { TextButton({ confirmRemove = false }) { Text("Keep it") } },
        )
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Quiet(label)
        Text(value, fontSize = 18.sp, lineHeight = 25.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
