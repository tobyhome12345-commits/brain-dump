package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.Work

@Composable
fun DumpScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    val busy = vm.work is Work.LoadingAi || vm.work is Work.Sorting
    Column(
        modifier.fillMaxSize().imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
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
            is Work.Idle -> SortButton(vm, focus::clearFocus)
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
