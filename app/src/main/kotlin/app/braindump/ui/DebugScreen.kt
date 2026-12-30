package app.braindump.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.Work
import app.braindump.core.AiCaseResult
import app.braindump.core.MUST_PASS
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
            AiTestSection(vm) { text ->
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Brain Dump AI tests", text))
            }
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

/** Runs the must-pass tests with the real model on made-up items. */
@Composable
private fun AiTestSection(vm: MainViewModel, copy: (String) -> Unit) {
    val tests = vm.aiTests
    val busy = vm.work is Work.LoadingAi || vm.work is Work.Sorting
    var copied by remember(tests) { mutableStateOf(false) }
    if (tests?.running != null) {
        KeepScreenOn()
        Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.padding(16.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(32.dp))
                Column {
                    Text("Test ${tests.results.size + 1} of ${MUST_PASS.size}", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Quiet(tests.running)
                }
            }
        }
        SecondButton("Stop tests", vm::stopAiTests)
    } else {
        SecondButton(if (tests == null) "Run AI tests" else "Run AI tests again", { if (!busy) vm.runAiTests() })
        Quiet(if (busy) "Wait for the sorting to finish first." else "Checks the real AI on this phone with made-up notes. Your saved lists are never touched.")
    }
    if (tests == null) return
    if (tests.running == null) {
        val passed = tests.results.count { it.passed }
        Text("$passed of ${MUST_PASS.size} passed", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        tests.problem?.let { ProblemCard(it) }
        if (tests.results.isNotEmpty()) BigButton(if (copied) "Copied!" else "Copy test results", { copy(vm.aiTestReport()); copied = true })
    }
    for (result in tests.results) AiTestCard(result)
}

@Composable
private fun AiTestCard(result: AiCaseResult) {
    val good = MaterialTheme.colorScheme.primary
    val bad = MaterialTheme.colorScheme.error
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (result.passed) "PASS" else "FAIL", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (result.passed) good else bad)
                Text(result.case.name, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Quiet("%.1f s".format(result.millis / 1000.0))
            }
            Quiet(result.case.dumps.joinToString("\n") { "“$it”" })
            Text("Ended up with:\n" + result.saved.joinToString("\n").ifEmpty { "Nothing saved" }, fontSize = 16.sp, lineHeight = 22.sp)
            if (!result.passed) Text("Should be:\n" + result.shouldBe.joinToString("\n").ifEmpty { "Nothing saved" }, color = bad, fontSize = 16.sp, lineHeight = 22.sp)
            result.error?.let { Text(it, color = bad, fontSize = 15.sp, lineHeight = 21.sp) }
            for (reply in result.replies) {
                Text(reply, fontSize = 12.sp, lineHeight = 17.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Quiet(label)
        Text(value, fontSize = 18.sp, lineHeight = 25.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}
