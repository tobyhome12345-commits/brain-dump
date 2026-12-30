package app.braindump.model

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.braindump.core.DownloadException
import app.braindump.core.ModelDownloader
import app.braindump.core.RemoteModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Qwen3 1.7B, 4-bit, Apache 2.0, from Google's LiteRT Community page. No login needed.
 * The link is pinned to one exact revision, so the file can never change under us.
 */
val DEFAULT_MODEL = RemoteModel(
    name = "Qwen3-1.7B-int4",
    url = "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/" +
        "3e71fdc616e563401dead2e0992fbf39c79390f6/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
    bytes = 977_184_032,
    sha256 = "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8",
)

data class InstalledModel(val name: String, val file: File)

sealed interface ModelState {
    data class Missing(val bytesSoFar: Long = 0, val error: String? = null) : ModelState
    data class Downloading(val bytes: Long) : ModelState
    data object Checking : ModelState
    data class Copying(val bytes: Long, val total: Long?) : ModelState
    data class Ready(val model: InstalledModel) : ModelState
}

/** Gets the AI model onto the phone and keeps track of it. */
interface Models {
    val state: StateFlow<ModelState>
    fun download()
    fun stop()
    fun chooseFile(uri: Uri)
    fun remove()
}

class PhoneModels(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onError: (String) -> Unit,
    private val remote: RemoteModel = DEFAULT_MODEL,
) : Models {
    private val folder = File(context.filesDir, "models").apply { mkdirs() }
    private val copying = File(folder, "chosen-file.tmp")
    private val downloader = ModelDownloader(remote, File(folder, remote.name + EXTENSION))
    private val _state = MutableStateFlow(find())
    override val state: StateFlow<ModelState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        copying.delete()
    }

    private fun find(error: String? = null): ModelState {
        val file = folder.listFiles().orEmpty().filter { it.name.endsWith(EXTENSION) }.maxByOrNull { it.lastModified() }
            ?: return ModelState.Missing(downloader.bytesOnDisk, error)
        return ModelState.Ready(InstalledModel(file.name.removeSuffix(EXTENSION), file))
    }

    override fun download() = start(ModelState.Downloading(downloader.bytesOnDisk)) {
        downloader.download(
            onProgress = { show(ModelState.Downloading(it)) },
            onVerifying = { show(ModelState.Checking) },
        )
    }

    override fun chooseFile(uri: Uri) = start(ModelState.Copying(0, null)) {
        withContext(Dispatchers.IO) { copy(uri) }
    }

    override fun stop() {
        job?.cancel()
        _state.value = find()
    }

    override fun remove() {
        job?.cancel()
        folder.listFiles().orEmpty().forEach { it.delete() }
        _state.value = find()
    }

    /** Runs one download or copy at a time. A new one waits until the old one has let go of its file. */
    private fun start(first: ModelState, work: suspend Work.() -> Unit) {
        val previous = job
        _state.value = first
        job = scope.launch(Dispatchers.Main) {
            previous?.cancelAndJoin()
            val error = try {
                Work(coroutineContext[Job]!!).work()
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError("Getting the model failed: $e")
                explain(e)
            }
            _state.value = find(error)
        }
    }

    private inner class Work(private val job: Job) {
        /** Ignores progress from a job that was stopped, so a paused screen stays paused. */
        fun show(state: ModelState) {
            if (job.isActive) _state.value = state
        }
    }

    private suspend fun Work.copy(uri: Uri) {
        val (displayName, size) = describe(uri)
        val free = folder.usableSpace
        if (size != null && free < size + ModelDownloader.SPARE_BYTES) {
            throw DownloadException("Not enough space to copy that file. Free up some space, then try again.")
        }
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("The file could not be opened")
            input.use {
                copying.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        done += count
                        show(ModelState.Copying(done, size))
                    }
                    output.fd.sync()
                }
            }
            val header = ByteArray(MAGIC.length)
            copying.inputStream().use { it.read(header) }
            if (header.decodeToString() != MAGIC) {
                throw DownloadException("That file isn't a .litertlm AI model. Please choose a different file.")
            }
            val name = displayName.removeSuffix(EXTENSION).replace(Regex("[^A-Za-z0-9._-]"), "_").take(80).ifEmpty { "chosen-model" }
            val target = File(folder, name + EXTENSION)
            if (!copying.renameTo(target)) throw IOException("The copied file could not be saved")
            target.setLastModified(System.currentTimeMillis())
            folder.listFiles().orEmpty().filter { it != target }.forEach { it.delete() }
        } finally {
            copying.delete()
        }
    }

    private fun describe(uri: Uri): Pair<String, Long?> {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let(cursor::getString)
                val size = cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let(cursor::getLong)
                return (name ?: "chosen-model") to size
            }
        }
        return "chosen-model" to null
    }

    private fun explain(error: Exception): String = when (error) {
        is DownloadException -> error.message!!
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketException,
        is java.net.SocketTimeoutException,
        -> "The internet connection dropped. Check your Wi-Fi, then carry on."
        else -> "Something went wrong: ${error.message ?: error::class.simpleName}"
    }

    private companion object {
        const val EXTENSION = ".litertlm"
        const val MAGIC = "LITERTLM"
    }
}
