package app.braindump.ui

import android.Manifest
import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.braindump.MainViewModel
import app.braindump.Screen
import app.braindump.core.ClockTime
import app.braindump.core.Reminders
import app.braindump.core.WhenText
import app.braindump.data.AppData
import app.braindump.remind.Check
import app.braindump.remind.CheckState

/** Every phone setting that matters for reminders, with a tick or what's wrong and how to fix it. */
@Composable
fun ChecksScreen(vm: MainViewModel, data: AppData, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        vm.recheckPhone()
        // After two "no"s Android stops asking, so the settings page is the only way left.
        val canAskAgain = (context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) == true
        if (!allowed && !canAskAgain) vm.checks.find { it.askPermission }?.let { vm.openPage(context, it) }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val problems = vm.checks.count { it.state == CheckState.PROBLEM }
        Text(
            when (problems) {
                0 -> "Everything I can check looks good!"
                1 -> "1 thing to look at"
                else -> "$problems things to look at"
            },
            fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
        )
        for (check in vm.checks) CheckCard(check) {
            if (check.askPermission) askPermission.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.openPage(context, check)
        }
        val test = data.reminders.waiting.find { it.item == Reminders.TEST }
        BigButton("Send a test reminder in 1 minute", vm::sendTestReminder, Modifier.padding(top = 8.dp))
        Quiet(
            if (test == null) "Tap it, lock your phone and wait. It should buzz."
            else "It's coming at ${WhenText.time(ClockTime(test.at.hour, test.at.minute, true))}. Lock your phone now and wait for it!",
        )
    }
}

@Composable
private fun CheckCard(check: Check, onFix: () -> Unit) {
    val (mark, meaning, color) = when (check.state) {
        CheckState.GOOD -> Triple("✓", "Good", MaterialTheme.colorScheme.primary)
        CheckState.PROBLEM -> Triple("!", "Problem", MaterialTheme.colorScheme.error)
        CheckState.CANT_TELL -> Triple("?", "Can't check", listColors[1])
    }
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp), MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
            Text(mark, Modifier.width(32.dp).semantics { contentDescription = "$meaning: ${check.name}" }, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(check.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Quiet(check.detail)
                check.steps.forEachIndexed { i, step -> Text("${i + 1}. $step", fontSize = 16.sp, lineHeight = 22.sp) }
                check.button?.let { SecondButton(it, onFix) }
            }
        }
    }
}

/** Only for things that stop reminders. Being on silent is the person's own choice. */
@Composable
fun ReminderWarning(vm: MainViewModel) {
    if (vm.checks.none { it.stopsReminders }) return
    Surface(
        Modifier.fillMaxWidth().clickable { vm.screen = Screen.CHECKS }, RoundedCornerShape(14.dp), MaterialTheme.colorScheme.errorContainer,
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Something could stop your reminders", Modifier.weight(1f), color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 16.sp)
            Text("Fix it", color = MaterialTheme.colorScheme.onErrorContainer, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
