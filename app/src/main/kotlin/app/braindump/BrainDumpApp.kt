package app.braindump

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.text.format.DateFormat
import androidx.annotation.VisibleForTesting
import app.braindump.ai.LiteRtAi
import app.braindump.ai.PhoneAi
import app.braindump.data.Store
import app.braindump.model.Models
import app.braindump.model.PhoneModels
import app.braindump.remind.Alarms
import app.braindump.remind.Phone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.time.LocalDateTime

/** The parts that outlive a single screen. */
class Services(
    val context: Context,
    scope: CoroutineScope,
    val store: Store,
    val models: Models,
    val ai: PhoneAi,
    /** 3/4 is the 3rd of April, not March 4th. */
    val dayFirst: Boolean = true,
    val clock: () -> LocalDateTime = LocalDateTime::now,
    val onMobileData: () -> Boolean,
) {
    val phone = Phone(context)
    val alarms = Alarms(context, store, clock).also { it.start(scope) }
}

class BrainDumpApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val realServices by lazy(::createServices)

    /** Only set by tests, to swap in a fake AI and a fake download. */
    @VisibleForTesting var servicesForTest: Services? = null

    val services: Services get() = servicesForTest ?: realServices

    private fun createServices(): Services {
        val dayFirst = DateFormat.getDateFormatOrder(this).let { it.indexOf('d') < it.indexOf('M') }
        val store = Store(File(filesDir, "brain-dump.json"), scope, dayFirst)
        val models = PhoneModels(this, scope, onError = { error ->
            store.update { it.copy(debug = it.debug.copy(lastError = error)) }
        })
        return Services(this, scope, store, models, LiteRtAi(this, store), dayFirst) {
            getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        }
    }
}
