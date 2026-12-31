package app.braindump

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.braindump.model.ModelState
import app.braindump.ui.BrainDumpTheme
import app.braindump.ui.ChecksScreen
import app.braindump.ui.DebugScreen
import app.braindump.ui.DumpScreen
import app.braindump.ui.EditItemDialog
import app.braindump.ui.IconAction
import app.braindump.ui.SavedScreen
import app.braindump.ui.SettingsScreen
import app.braindump.ui.SetupScreen
import app.braindump.ui.TodayScreen

class MainActivity : ComponentActivity() {
    private val services by lazy { (application as BrainDumpApp).services }

    private val vm by viewModels<MainViewModel> { viewModelFactory { initializer { MainViewModel(services) } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openFrom(intent)
        val clear = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(clear, clear)
        setContent {
            BrainDumpTheme {
                App(vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** Tapping a reminder opens its item. Coming back later from the recent apps screen doesn't open it again. */
    private fun openFrom(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) intent.data?.lastPathSegment?.let(vm::open)
    }

    override fun onStop() {
        services.store.writeNow()
        super.onStop()
    }
}

@Composable
fun App(vm: MainViewModel) {
    val data by vm.data.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val context = LocalContext.current
    DisposableEffect(vm) {
        vm.checkDate()
        val everyMinute = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = vm.checkDate()
        }
        val filter = IntentFilter(Intent.ACTION_TIME_TICK).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        context.registerReceiver(everyMinute, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(everyMinute) }
    }
    LifecycleResumeEffect(vm) {
        vm.checkDate()
        vm.recheckPhone()
        onPauseOrDispose {}
    }
    BackHandler(vm.screen != Screen.DUMP, vm::back)
    data.saved.find { it.id == vm.editing }?.let { item ->
        EditItemDialog(vm, item, data.saved.mapNotNull { it.list }.distinct()) { vm.editing = null }
    }

    Scaffold(
        topBar = { TopBar(vm) },
        bottomBar = { if (vm.screen in tabs) Tabs(vm) },
    ) { padding ->
        val inside = Modifier.padding(padding).consumeWindowInsets(padding)
        when {
            vm.screen == Screen.DEBUG -> DebugScreen(vm, data.debug, model, inside)
            vm.screen == Screen.SETTINGS -> SettingsScreen(vm, data, inside)
            vm.screen == Screen.CHECKS -> ChecksScreen(vm, data, inside)
            vm.screen == Screen.TODAY -> TodayScreen(vm, data, inside)
            vm.screen == Screen.SAVED -> SavedScreen(vm, data, inside)
            model is ModelState.Ready -> DumpScreen(vm, data, inside)
            else -> SetupScreen(vm, model, inside)
        }
    }
}

private val tabs = setOf(Screen.DUMP, Screen.TODAY, Screen.SAVED)

@Composable
private fun TopBar(vm: MainViewModel) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = when (vm.screen) {
            Screen.DUMP -> "Brain Dump"
            Screen.TODAY -> "Today"
            Screen.SAVED -> "Saved"
            Screen.SETTINGS -> "Settings"
            Screen.CHECKS -> "Reminders check"
            Screen.DEBUG -> "Debug"
        }
        if (vm.screen !in tabs) IconAction(R.drawable.ic_back, "Back", vm::back)
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (vm.screen in tabs) {
            IconAction(R.drawable.ic_debug, "Debug", { vm.screen = Screen.DEBUG })
            IconAction(R.drawable.ic_settings, "Settings", { vm.screen = Screen.SETTINGS })
        }
    }
}

@Composable
private fun Tabs(vm: MainViewModel) {
    NavigationBar {
        Tab(vm, Screen.DUMP, R.drawable.ic_edit, "Dump")
        Tab(vm, Screen.TODAY, R.drawable.ic_today, "Today")
        Tab(vm, Screen.SAVED, R.drawable.ic_list, "Saved lists")
    }
}

@Composable
private fun RowScope.Tab(vm: MainViewModel, screen: Screen, icon: Int, label: String) {
    NavigationBarItem(
        selected = vm.screen == screen,
        onClick = { vm.screen = screen },
        icon = { Icon(painterResource(icon), null) },
        label = { Text(label, fontSize = 14.sp) },
    )
}
