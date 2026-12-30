package app.braindump.ai

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import app.braindump.core.AiRequest
import app.braindump.core.TextAi
import app.braindump.data.DebugInfo
import app.braindump.data.Store
import app.braindump.model.InstalledModel
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** An AI that has to be loaded from a model file before it can answer. */
interface PhoneAi : TextAi {
    /** Loads [model], or does nothing if it is already loaded. */
    suspend fun prepare(model: InstalledModel)
    suspend fun unload()
}

/**
 * Runs the model with LiteRT-LM on its own background thread.
 * GPU first. If the GPU can't load the model, fails part way, or crashed the app last time, it uses the CPU.
 */
class LiteRtAi(private val context: Context, private val store: Store) : PhoneAi {
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "brain-dump-ai") }.asCoroutineDispatcher()
    private val lock = Mutex()
    private val gpuMarker = File(context.filesDir, "gpu-in-use")

    private class Loaded(val engine: Engine, val model: InstalledModel, val onGpu: Boolean)

    private var loaded: Loaded? = null
    private var forceJson = true
    private var checkedLastRun = false

    override suspend fun prepare(model: InstalledModel) = onAiThread {
        noticeGpuCrash()
        val wantGpu = !store.data.value.debug.useCpu
        val current = loaded
        // A GPU that failed to load sets useCpu, so onGpu and wantGpu only differ when the setting changed.
        if (current != null && current.model == model && current.onGpu == wantGpu) return@onAiThread
        load(model, wantGpu)
    }

    override suspend fun unload() = onAiThread { close() }

    override suspend fun generate(request: AiRequest, attempt: Int): String = onAiThread {
        while (true) {
            val current = checkNotNull(loaded) { "The AI is not loaded" }
            try {
                return@onAiThread guardGpu(current.onGpu) { current.engine.ask(request, attempt, forceJson) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when {
                    // Not every model file supports forced JSON. The reply is checked in code either way.
                    forceJson -> {
                        forceJson = false
                        debug { copy(lastError = "Forced JSON failed, trying without it: ${e.describe()}") }
                    }
                    current.onGpu -> {
                        debug { copy(useCpu = true, lastError = "The GPU failed while sorting, switched to CPU: ${e.describe()}") }
                        load(current.model, wantGpu = false)
                    }
                    else -> throw e
                }
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private suspend fun load(model: InstalledModel, wantGpu: Boolean) {
        close()
        forceJson = true
        if (wantGpu) {
            try {
                return guardGpu(true) { start(model, Backend.GPU(), onGpu = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debug { copy(useCpu = true, lastError = "The GPU could not load the model, switched to CPU: ${e.describe()}") }
            }
        }
        start(model, Backend.CPU(), onGpu = false)
    }

    private fun start(model: InstalledModel, backend: Backend, onGpu: Boolean) {
        val began = System.nanoTime()
        val cache = File(context.cacheDir, "litertlm").apply { mkdirs() }
        val engine = Engine(
            EngineConfig(modelPath = model.file.path, backend = backend, maxNumTokens = MAX_TOKENS, cacheDir = cache.path),
        )
        try {
            engine.initialize()
        } catch (e: Exception) {
            runCatching { engine.close() }
            throw e
        }
        loaded = Loaded(engine, model, onGpu)
        debug { copy(backend = if (onGpu) "GPU" else "CPU", loadMs = (System.nanoTime() - began) / 1_000_000) }
    }

    private fun close() {
        loaded?.engine?.close()
        loaded = null
        debug { copy(backend = null) }
    }

    /**
     * A bad GPU driver can crash the whole app, which no try/catch can stop.
     * The marker file survives the crash, so [noticeGpuCrash] can pick the CPU next time.
     */
    private inline fun <T> guardGpu(onGpu: Boolean, work: () -> T): T {
        if (!onGpu) return work()
        gpuMarker.createNewFile()
        try {
            return work()
        } finally {
            gpuMarker.delete()
        }
    }

    private fun noticeGpuCrash() {
        if (checkedLastRun) return
        checkedLastRun = true
        if (!gpuMarker.delete()) return
        val lastExit = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        when (lastExit?.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE ->
                debug { copy(useCpu = true, lastError = "The app crashed while using the GPU, so it switched to CPU.") }
            ApplicationExitInfo.REASON_LOW_MEMORY ->
                debug { copy(lastError = "Android closed the app to free up memory while the AI was working.") }
        }
    }

    private suspend fun <T> onAiThread(work: suspend () -> T): T = lock.withLock { withContext(thread) { work() } }

    private fun debug(change: DebugInfo.() -> DebugInfo) = store.update { it.copy(debug = it.debug.change()) }

    private companion object {
        const val MAX_TOKENS = 4096
    }
}

fun Throwable.describe(): String = "${this::class.simpleName}: ${message?.take(600)}"
