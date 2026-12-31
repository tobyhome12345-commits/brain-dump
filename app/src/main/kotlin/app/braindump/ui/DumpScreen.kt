package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.Work
import app.braindump.LastDump
import app.braindump.core.ChangeKind
import app.braindump.core.WhenText
import app.braindump.data.AppData

@Composable
fun DumpScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val busy = vm.work is Work.LoadingAi || vm.work is Work.Sorting
    Column(
        modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ReminderWarning(vm)
        TextField(
            value = vm.draft,
            onValueChange = vm::type,
            modifier = Modifier.fillMaxWidth().weight(1f).testTag("ramble"),
            readOnly = busy,
            placeholder = { Text("What's in your head? Just type it all out, messy is fine.", fontSize = 19.sp, lineHeight = 27.sp) },
            textStyle = TextStyle(fontSize = 19.sp, lineHeight = 27.sp),
            shape = RoundedCornerShape(20.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
            ),
        )
        when (val work = vm.work) {
            is Work.Idle -> {
                vm.lastDump?.let { LastDumpCard(vm, data, it) }
                SortButton(vm, focus::clearFocus)
            }
            is Work.Problem -> {
                ProblemCard(work.message)
                SortButton(vm, focus::clearFocus)
            }
            is Work.LoadingAi -> Busy("Waking up the AI…", "The first time can take a while.", null, vm::cancel)
            is Work.Sorting -> Busy(
                if (work.total == 1) "Sorting…" else "Sorting part ${work.part} of ${work.total}…",
                "This all happens on your phone.",
                if (work.total == 1) null else (work.part - 1f) / work.total,
                vm::cancel,
            )
        }
    }
}

/** "Updated: Dentist, Tomorrow 6:30", with Undo for 8 seconds. */
@Composable
private fun LastDumpCard(vm: MainViewModel, data: AppData, dump: LastDump) {
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 8.dp)) {
            Column(
                Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (change in dump.changes) {
                    val item = change.after ?: change.before ?: continue
                    val what = when (change.kind) {
                        // The list turns up a moment later, once the AI has picked it.
                        ChangeKind.ADDED -> data.saved.find { it.id == item.id }?.list?.let { "Added to $it" } ?: "Added"
                        ChangeKind.UPDATED -> if (!change.onlyList) "Updated" else {
                            data.saved.find { it.id == item.id }?.list?.let { "Moved to $it" } ?: "Taken out of ${change.before?.list}"
                        }
                        ChangeKind.REMOVED -> "Removed"
                        ChangeKind.ALREADY_SAVED -> "Already saved"
                    }
                    val time = WhenText.inSentence(item, vm.today)
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$what: ") }
                            append(listOfNotNull(item.text, time).joinToString(", "))
                        },
                        fontSize = 17.sp, lineHeight = 23.sp,
                    )
                    if (change.after?.time?.sure == false && change.kind != ChangeKind.REMOVED) Row(verticalAlignment = Alignment.CenterVertically) {
                        Quiet("Is that am or pm?", Modifier.weight(1f))
                        TextButton({ vm.fixTime(item.id, pm = false) }) { Text("am", fontSize = 17.sp) }
                        TextButton({ vm.fixTime(item.id, pm = true) }) { Text("pm", fontSize = 17.sp) }
                    }
                }
                if (dump.skipped.isNotEmpty()) Quiet("I didn't save these bits:")
                for (phrase in dump.skipped) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Quiet("“$phrase”", Modifier.weight(1f))
                        TextButton({ vm.addSkipped(phrase) }) { Text("Add", fontSize = 16.sp) }
                    }
                }
            }
            if (vm.canUndo != null) TextButton(vm::undo, Modifier.align(Alignment.End).heightIn(min = 48.dp)) {
                Text("Undo", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun SortButton(vm: MainViewModel, hideKeyboard: () -> Unit) {
    BigButton("Sort it", { hideKeyboard(); vm.sort() })
}

@Composable
private fun Busy(title: String, detail: String, progress: Float?, onCancel: () -> Unit) {
    KeepScreenOn()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(Modifier.size(32.dp))
        Column {
            Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Quiet(detail)
        }
    }
    if (progress != null) LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().height(8.dp))
    SecondButton("Cancel", onCancel)
}
