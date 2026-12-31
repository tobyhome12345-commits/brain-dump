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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.braindump.model.ModelState
import app.braindump.ui.BrainDumpTheme
import app.braindump.ui.DebugScreen
import app.braindump.ui.DumpScreen
import app.braindump.ui.IconAction
import app.braindump.ui.SavedScreen
import app.braindump.ui.SetupScreen

class MainActivity : ComponentActivity() {
    private val services by lazy { (application as BrainDumpApp).services }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val clear = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(clear, clear)
        setContent {
            BrainDumpTheme {
                App(viewModel(factory = viewModelFactory { initializer { MainViewModel(services) } }))
            }
        }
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
    BackHandler(vm.screen != Screen.DUMP) { vm.screen = Screen.DUMP }

    Scaffold(
        topBar = { TopBar(vm) },
        bottomBar = { if (vm.screen != Screen.DEBUG) Tabs(vm) },
    ) { padding ->
        val inside = Modifier.padding(padding).consumeWindowInsets(padding)
        when {
            vm.screen == Screen.DEBUG -> DebugScreen(vm, data.debug, model, inside)
            vm.screen == Screen.SAVED -> SavedScreen(vm, data, inside)
            model is ModelState.Ready -> DumpScreen(vm, data, inside)
            else -> SetupScreen(vm, model, inside)
        }
    }
}

@Composable
private fun TopBar(vm: MainViewModel) {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 60.dp).padding(start = 20.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val title = when (vm.screen) {
            Screen.DUMP -> "Brain Dump"
            Screen.SAVED -> "Saved"
            Screen.DEBUG -> "Debug"
        }
        if (vm.screen == Screen.DEBUG) IconAction(R.drawable.ic_back, "Back", { vm.screen = Screen.DUMP })
        Text(title, Modifier.weight(1f).semantics { heading() }, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        if (vm.screen != Screen.DEBUG) IconAction(R.drawable.ic_debug, "Debug", { vm.screen = Screen.DEBUG })
    }
}

@Composable
private fun Tabs(vm: MainViewModel) {
    NavigationBar {
        Tab(vm, Screen.DUMP, R.drawable.ic_edit, "Dump")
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
