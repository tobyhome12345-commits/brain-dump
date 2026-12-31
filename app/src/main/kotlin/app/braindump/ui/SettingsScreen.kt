package app.braindump.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.BackupStep
import app.braindump.MainViewModel
import app.braindump.Screen
import app.braindump.core.ClockTime
import app.braindump.core.WhenText
import app.braindump.count
import app.braindump.data.AppData
import app.braindump.data.BackupFile
import app.braindump.remind.CheckState
import java.time.Instant
import java.time.ZoneId

@Composable
fun SettingsScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    var pickingTime by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::saveBackup) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::checkBackup) }
    val dayTime = with(data.reminderSettings) { ClockTime(dayHour, dayMinute, true) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Title("When to remind me")
        ReminderChoices(data.reminderSettings.minutesBefore, null) { it?.let(vm::remindBefore) }
        Quiet("You can change this for one thing by tapping it.")
        SecondButton("Things with no time: ${WhenText.time(dayTime)}", { pickingTime = true })
        val problems = vm.checks.count { it.state == CheckState.PROBLEM }
        SecondButton(if (problems == 0) "Reminders check" else "Reminders check: ${count(problems, "problem")}", { vm.screen = Screen.CHECKS })

        Title("Backup", Modifier.padding(top = 20.dp))
        Quiet("Saves your lists, your original text and these settings to a file you choose. Anyone with the file can read it. The AI isn't in it.")
        BigButton("Save a backup", { save.launch("brain-dump-${vm.today}.json") })
        // Some file apps don't know what a .json file is, so every file can be picked. It's checked before anything happens.
        SecondButton("Load a backup", { load.launch(arrayOf("*/*")) })
        when (val step = vm.backup) {
            is BackupStep.Said -> Text(step.message, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            is BackupStep.Problem -> ProblemCard(step.message)
            is BackupStep.Ready, null -> {}
        }
        if (vm.beforeBackup != null) SecondButton("Put my old things back", vm::undoBackup)
    }
    if (pickingTime) PickTime(dayTime, { pickingTime = false }, vm::remindAt)
    (vm.backup as? BackupStep.Ready)?.let { AskToReplace(vm, data, it.file) }
}

/** Shows what's in the file, and only replaces things after a yes. */
@Composable
private fun AskToReplace(vm: MainViewModel, data: AppData, file: BackupFile) {
    val inside = file.data
    val made = Instant.ofEpochMilli(file.madeAt).atZone(ZoneId.systemDefault())
    AlertDialog(
        onDismissRequest = { vm.backup = null },
        title = { Text("Load this backup?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Made ${WhenText.date(made.toLocalDate(), vm.today)} at ${WhenText.time(ClockTime(made.hour, made.minute, true))}", fontSize = 17.sp)
                Text(
                    "In it: ${count(inside.saved.size, "thing")}, ${count(inside.saved.mapNotNull { it.list }.distinct().size, "list")} and " +
                        "${count(inside.originals.size, "original dump")}.",
                    fontSize = 17.sp,
                )
                if (inside.saved.isNotEmpty()) Quiet(inside.saved.take(SHOWN).joinToString("\n") { "• ${it.text}" } + if (inside.saved.size > SHOWN) "\nand ${inside.saved.size - SHOWN} more" else "")
                Text("It replaces everything you have now: ${count(data.saved.size, "thing")}.", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { TextButton({ vm.loadBackup(file) }) { Text("Replace", fontSize = 17.sp) } },
        dismissButton = { TextButton({ vm.backup = null }) { Text("Cancel", fontSize = 17.sp) } },
    )
}

@Composable
private fun Title(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.semantics { heading() }, fontSize = 20.sp, fontWeight = FontWeight.Bold)

private const val SHOWN = 6
