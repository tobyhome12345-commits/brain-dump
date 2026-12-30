package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.R
import app.braindump.core.Category
import app.braindump.data.AppData
import app.braindump.data.Item
import app.braindump.data.Original

@Composable
fun SavedScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    var showOriginals by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (category in Category.entries) {
            val group = data.saved.filter { it.category == category }
            item(key = category.name) {
                SectionTitle(category, group.size)
                if (group.isEmpty()) Quiet("Nothing saved here yet")
            }
            items(group, key = { it.id }) { SavedItem(vm, it) }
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
private fun SavedItem(vm: MainViewModel, item: Item) {
    val isTodo = item.category == Category.TODO
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.heightIn(min = 60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            val tick = Modifier.toggleable(item.done, role = Role.Checkbox) { vm.toggleDone(item.id) }
            Row(
                (if (isTodo) tick else Modifier).weight(1f).padding(start = if (isTodo) 12.dp else 16.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (isTodo) Checkbox(item.done, onCheckedChange = null)
                Text(
                    item.text,
                    fontSize = 18.sp,
                    lineHeight = 25.sp,
                    color = if (item.done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    textDecoration = if (item.done) TextDecoration.LineThrough else null,
                )
            }
            IconAction(R.drawable.ic_delete, "Delete ${item.text}", { vm.deleteSaved(item.id) })
        }
    }
}

@Composable
private fun OriginalText(vm: MainViewModel, original: Original) {
    Row(verticalAlignment = Alignment.Top) {
        SelectionContainer(Modifier.weight(1f).padding(top = 12.dp)) { Quiet(original.text) }
        IconAction(R.drawable.ic_delete, "Delete this original text", { vm.deleteOriginal(original.id) })
    }
}
