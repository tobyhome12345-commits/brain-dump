package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.braindump.MainViewModel
import app.braindump.core.ClockTime
import app.braindump.core.Item
import app.braindump.core.ReminderSettings
import app.braindump.core.WhenText
import app.braindump.core.after
import app.braindump.core.on
import app.braindump.core.sure
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** Edit one saved item: its words, date, time and list. Nothing changes until Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditItemDialog(vm: MainViewModel, item: Item, lists: List<String>, onClose: () -> Unit) {
    var edited by remember(item.id) { mutableStateOf(item.on(vm.today)) }
    var pickingDate by remember { mutableStateOf(false) }
    var pickingTime by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).imePadding().navigationBarsPadding().fillMaxWidth(), RoundedCornerShape(24.dp), MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("Edit", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = edited.text,
                    onValueChange = { edited = edited.copy(text = it) },
                    modifier = Modifier.fillMaxWidth().testTag("edit-text"),
                    textStyle = TextStyle(fontSize = 19.sp, lineHeight = 26.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                )
                WhenRow(
                    edited.date?.let { "Date: ${WhenText.date(it, vm.today)}" } ?: "Add a date", edited.date != null, "Clear date",
                    onPick = { pickingDate = true }, onClear = { edited = edited.copy(date = null, part = null).withoutLooseLead() },
                )
                WhenRow(
                    (edited.time?.let(WhenText::time) ?: edited.part)?.let { "Time: $it" } ?: "Add a time", edited.time != null || edited.part != null, "Clear time",
                    onPick = { pickingTime = true }, onClear = { edited = edited.copy(time = null, end = null, part = null).withoutLooseLead() },
                )
                if (edited.time != null) {
                    WhenRow(
                        edited.end?.let { "Until: ${WhenText.time(it)}" } ?: "Add an end time", edited.end != null, "Clear end time",
                        onPick = { pickingEnd = true }, onClear = { edited = edited.copy(end = null) },
                    )
                }
                edited.time?.takeIf { !it.sure }?.let { time ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        SecondButton("${WhenText.time(time)} am", { edited = edited.sure(pm = false) }, Modifier.weight(1f))
                        SecondButton("${WhenText.time(time)} pm", { edited = edited.sure(pm = true) }, Modifier.weight(1f))
                    }
                }
                if (edited.date != null && edited.time?.sure == true) {
                    Text("Remind me", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    ReminderChoices(edited.remind, "The usual") { edited = edited.copy(remind = it) }
                }
                Quiet(vm.reminderFor(edited))
                edited.repeat?.let { repeat ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Quiet("Repeats ${WhenText.repeats(repeat, edited.part.takeIf { edited.date == null })}", Modifier.weight(1f))
                        TextButton({ edited = edited.copy(repeat = null).withoutLooseLead() }) { Text("Stop repeating", fontSize = 16.sp) }
                    }
                }
                OutlinedTextField(
                    value = edited.list.orEmpty(),
                    onValueChange = { edited = edited.copy(list = it) },
                    modifier = Modifier.fillMaxWidth().testTag("edit-list"),
                    label = { Text("List") },
                    supportingText = { Text("Leave it empty and the AI picks one") },
                    singleLine = true,
                    textStyle = TextStyle(fontSize = 19.sp),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(16.dp),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (list in lists) {
                        FilterChip(
                            selected = list == edited.list,
                            onClick = { edited = edited.copy(list = list) },
                            label = { Text(list, fontSize = 17.sp) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SecondButton("Cancel", onClose, Modifier.weight(1f))
                    BigButton("Save", { if (edited.text.isNotBlank()) { vm.edit(edited); onClose() } }, Modifier.weight(1.4f))
                }
            }
        }
    }
    if (pickingDate) PickDate(edited.date ?: vm.today, { pickingDate = false }) { date ->
        // Moving something that is every Friday to a Thursday makes it every Thursday.
        val repeat = edited.repeat?.let { if (it.days.size == 1) it.copy(days = setOf(date.dayOfWeek.value)) else it }
        edited = edited.copy(date = date, repeat = repeat)
    }
    if (pickingTime) PickTime(edited.time, { pickingTime = false }) { edited = edited.copy(time = it, end = edited.end?.after(it), part = null) }
    if (pickingEnd) PickTime(edited.end ?: edited.time, { pickingEnd = false }) { edited = edited.copy(end = it) }
}

private fun Item.withoutLooseLead() = if (hasWhen) this else copy(lead = null, part = null)

@Composable
private fun WhenRow(label: String, canClear: Boolean, clearLabel: String, onPick: () -> Unit, onClear: () -> Unit) {
    Column {
        SecondButton(label, onPick)
        if (canClear) TextButton(onClear) { Text(clearLabel, fontSize = 16.sp) }
    }
}

/** [usual] adds a choice for "no choice of its own", which is null. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReminderChoices(selected: Int?, usual: String?, onPick: (Int?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in listOfNotNull(usual).map { null } + ReminderSettings.CHOICES) {
            FilterChip(
                selected = choice == selected,
                onClick = { onPick(choice) },
                label = { Text(choice?.let(ReminderSettings::name) ?: usual.orEmpty(), fontSize = 16.sp) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(start: LocalDate, onClose: () -> Unit, onPicked: (LocalDate) -> Unit) {
    // The picker works in UTC midnights, whatever the phone's time zone is.
    val state = rememberDatePickerState(initialSelectedDateMillis = start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton({
                state.selectedDateMillis?.let { onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("Use this date", fontSize = 17.sp) }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel", fontSize = 17.sp) } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickTime(start: ClockTime?, onClose: () -> Unit, onPicked: (ClockTime) -> Unit) {
    val state = rememberTimePickerState(start?.hour ?: 12, start?.minute ?: 0, is24Hour = false)
    AlertDialog(
        onDismissRequest = onClose,
        text = { TimePicker(state) },
        confirmButton = {
            TextButton({ onPicked(ClockTime(state.hour, state.minute, sure = true)); onClose() }) { Text("Use this time", fontSize = 17.sp) }
        },
        dismissButton = { TextButton(onClose) { Text("Cancel", fontSize = 17.sp) } },
    )
}
