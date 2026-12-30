package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.R
import app.braindump.core.Category
import app.braindump.data.Item
import app.braindump.data.Review

/** The sorted lists, before Save. Everything here can be edited, moved or deleted. */
@Composable
fun ReviewScreen(vm: MainViewModel, review: Review, modifier: Modifier = Modifier) {
    var showOriginal by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "help") { Quiet("Check it over. Tap any line to edit it.") }
            for (category in Category.entries) {
                val group = review.items.filter { it.category == category }
                item(key = category.name) {
                    SectionTitle(category, group.size)
                    if (group.isEmpty()) Quiet("Nothing here")
                }
                items(group, key = { it.id }) { ReviewItem(vm, it) }
            }
            if (review.leftOut.isNotEmpty()) {
                item(key = "left-out") {
                    Column(Modifier.padding(top = 20.dp, bottom = 4.dp)) {
                        Text("Not in any list", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Quiet("The AI skipped these bits of your text.")
                    }
                }
                items(review.leftOut, key = { "left-$it" }) { phrase ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(phrase, Modifier.weight(1f), fontSize = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ vm.addLeftOut(phrase) }) { Text("Add", fontSize = 17.sp) }
                    }
                }
            }
            item(key = "original") {
                TextButton({ showOriginal = !showOriginal }, Modifier.padding(top = 12.dp)) {
                    Text(if (showOriginal) "Hide my original text" else "Show my original text", fontSize = 16.sp)
                }
                if (showOriginal) SelectionContainer { Quiet(review.original) }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SecondButton("Go back", { confirmDiscard = true }, Modifier.weight(1f))
            BigButton("Save", vm::save, Modifier.weight(1.6f))
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Go back to your text?") },
            text = { Text("These sorted lists will be thrown away. Your original text stays in the box.") },
            confirmButton = { TextButton(vm::discardReview) { Text("Go back") } },
            dismissButton = { TextButton({ confirmDiscard = false }) { Text("Keep sorting") } },
        )
    }
}

@Composable
private fun ReviewItem(vm: MainViewModel, item: Item) {
    // Kept here so typing never jumps while the change travels to the store and back.
    var text by remember(item.id) { mutableStateOf(item.text) }
    var menuOpen by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
        Column {
            BasicTextField(
                value = text,
                onValueChange = { text = it; vm.editItem(item.id, it) },
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp)
                    .semantics { contentDescription = "Edit item" },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface, fontSize = 18.sp, lineHeight = 25.sp,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            )
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    TextButton({ menuOpen = true }) { Text("Move", fontSize = 16.sp) }
                    DropdownMenu(menuOpen, { menuOpen = false }, containerColor = MaterialTheme.colorScheme.surfaceContainerHighest) {
                        Category.entries.filter { it != item.category }.forEach { category ->
                            DropdownMenuItem(
                                text = { Text("To ${category.title}", fontSize = 17.sp) },
                                onClick = { menuOpen = false; vm.moveItem(item.id, category) },
                            )
                        }
                    }
                }
                IconAction(R.drawable.ic_delete, "Delete ${item.text}", { vm.deleteItem(item.id) })
            }
        }
    }
}
