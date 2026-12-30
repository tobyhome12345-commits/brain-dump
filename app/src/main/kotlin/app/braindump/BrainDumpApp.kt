package app.braindump

import android.app.Application
import android.net.ConnectivityManager
import androidx.annotation.VisibleForTesting
import app.braindump.ai.LiteRtAi
import app.braindump.ai.PhoneAi
import app.braindump.data.Store
import app.braindump.model.Models
import app.braindump.model.PhoneModels
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/** The parts that outlive a single screen. */
class Services(val store: Store, val models: Models, val ai: PhoneAi, val onMobileData: () -> Boolean)

class BrainDumpApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val realServices by lazy(::createServices)

    /** Only set by tests, to swap in a fake AI and a fake download. */
    @VisibleForTesting var servicesForTest: Services? = null

    val services: Services get() = servicesForTest ?: realServices

    private fun createServices(): Services {
        val store = Store(File(filesDir, "brain-dump.json"), scope)
        val models = PhoneModels(this, scope, onError = { error ->
            store.update { it.copy(debug = it.debug.copy(lastError = error)) }
        })
        return Services(store, models, LiteRtAi(this, store)) {
            getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
        }
    }
}
