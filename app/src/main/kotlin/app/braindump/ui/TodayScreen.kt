package app.braindump.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.braindump.MainViewModel
import app.braindump.core.Agenda
import app.braindump.data.AppData

/** Late things, today and tomorrow in one place, whatever list they are in. */
@Composable
fun TodayScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    val agenda = Agenda.of(data.saved, vm.now)
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "warning") { ReminderWarning(vm) }
        if (agenda.isEmpty) item(key = "empty") { Quiet("Nothing for today or tomorrow. Enjoy it!", Modifier.padding(top = 20.dp)) }
        for ((title, color, group) in listOf(
            Triple("Late", lateColor, agenda.late), Triple("Today", listColors[0], agenda.today), Triple("Tomorrow", listColors[2], agenda.tomorrow),
        )) {
            if (group.isEmpty()) continue
            item(key = "title $title") { SectionTitle(title, color, group.size) }
            items(group, key = { it.id }) { SavedItem(vm, it) }
        }
    }
}
