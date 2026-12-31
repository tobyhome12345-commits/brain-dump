package app.braindump.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.R
import app.braindump.core.ClockTime
import app.braindump.core.Every
import app.braindump.core.Item
import app.braindump.core.WhenText
import app.braindump.data.AppData
import app.braindump.data.Original

@Composable
fun SavedScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    var showOriginals by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    data.saved.find { it.id == editing }?.let { item ->
        EditItemDialog(vm, item, data.saved.mapNotNull { it.list }.distinct()) { editing = null }
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (data.saved.isEmpty()) item(key = "empty") { Quiet("Nothing saved yet", Modifier.padding(top = 20.dp)) }
        if (vm.makingLists) item(key = "making") {
            Row(Modifier.padding(top = 20.dp, bottom = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text("Making your lists…", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        val soonest = WhenText.soonestFirst(vm.today)
        // Things the AI hasn't put in a list yet come first, with no heading.
        items(data.saved.filter { it.list == null }.sortedWith(soonest), key = { it.id }) { SavedItem(vm, it) { editing = it.id } }
        data.saved.filter { it.list != null }.groupBy { it.list!! }.entries.forEachIndexed { i, (list, group) ->
            item(key = "list $list") { SectionTitle(list, listColors[i % listColors.size], group.size) }
            items(group.sortedWith(soonest), key = { it.id }) { SavedItem(vm, it) { editing = it.id } }
        }
        if (data.originals.isNotEmpty()) {
            item(key = "originals") {
                TextButton({ showOriginals = !showOriginals }, Modifier.padding(top = 16.dp)) {
                    Text(if (showOriginals) "Hide my original text" else "Show my original text", fontSize = 16.sp)
                }
            }
            if (showOriginals) items(data.originals.asReversed(), key = { it.id }) { OriginalText(vm, it) }
        }
    }
}

@Composable
private fun SavedItem(vm: MainViewModel, item: Item, onEdit: () -> Unit) {
    var fixingTime by remember { mutableStateOf(false) }
    val time = item.time
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // A birthday isn't a job to tick off.
            val canTick = item.repeat?.every != Every.YEAR
            if (canTick) {
                Checkbox(item.done, { vm.toggleDone(item.id) }, Modifier.semantics { contentDescription = "Done: ${item.text}" })
            }
            Column(
                Modifier.weight(1f).clickable(onClickLabel = "Edit", onClick = onEdit)
                    .padding(start = if (canTick) 4.dp else 16.dp, top = 14.dp, bottom = 14.dp),
            ) {
                Text(
                    item.text,
                    fontSize = 18.sp,
                    lineHeight = 25.sp,
                    color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                )
                WhenText.full(item, vm.today)?.let {
                    Text(it, Modifier.padding(top = 2.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = whenColor)
                }
            }
            if (time != null && !time.sure) TextButton({ fixingTime = true }) { Text("am or pm?", fontSize = 16.sp) }
            IconAction(R.drawable.ic_delete, "Delete ${item.text}", { vm.deleteSaved(item.id) })
        }
    }
    if (fixingTime && time != null) {
        AlertDialog(
            onDismissRequest = { fixingTime = false },
            title = { Text("${item.text}: am or pm?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (choice in listOf(time.sure(pm = false), time.sure(pm = true))) {
                        BigButton(WhenText.time(choice), { fixingTime = false; vm.edit(item.copy(time = choice)) })
                    }
                }
            },
            confirmButton = { TextButton({ fixingTime = false }) { Text("Leave it") } },
        )
    }
}

fun ClockTime.sure(pm: Boolean) = ClockTime(hour % 12 + if (pm) 12 else 0, minute, true)

@Composable
private fun OriginalText(vm: MainViewModel, original: Original) {
    Row(verticalAlignment = Alignment.Top) {
        SelectionContainer(Modifier.weight(1f).padding(top = 12.dp)) { Quiet(original.text) }
        IconAction(R.drawable.ic_delete, "Delete this original text", { vm.deleteOriginal(original.id) })
    }
}
