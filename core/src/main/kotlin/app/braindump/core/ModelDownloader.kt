package app.braindump.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** What to download, and how to tell that it arrived in one piece. */
data class RemoteModel(val name: String, val url: String, val bytes: Long, val sha256: String)

/** A download problem that trying again straight away will not fix. */
class DownloadException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Downloads into "<target>.part" and only renames it once the size and SHA-256 match.
 * A stopped or failed download keeps its .part file, and the next call carries on from there.
 */
class ModelDownloader(
    private val model: RemoteModel,
    private val target: File,
    private val retryDelaysMs: List<Long> = listOf(1_000, 3_000, 8_000),
) {
    private val part = File(target.path + ".part")

    val bytesOnDisk: Long get() = part.length()

    suspend fun download(onProgress: (Long) -> Unit, onVerifying: () -> Unit) {
        withContext(Dispatchers.IO) {
            target.parentFile?.mkdirs()
            fetchWithRetries(onProgress)
            onVerifying()
            if (sha256(part) != model.sha256) {
                part.delete()
                throw DownloadException("The downloaded file was damaged, so it was deleted. Please download it again.")
            }
            if (!part.renameTo(target)) throw DownloadException("Couldn't save the finished model file.")
        }
    }

    private suspend fun fetchWithRetries(onProgress: (Long) -> Unit) {
        var failures = 0
        while (part.length() != model.bytes) {
            val before = part.length()
            try {
                fetchOnce(onProgress)
                if (part.length() < model.bytes) throw IOException("The connection closed early")
            } catch (e: DownloadException) {
                throw e
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                // Getting more data means the connection works, so start counting failures again.
                if (part.length() > before) failures = 0
                if (failures >= retryDelaysMs.size) throw e
                delay(retryDelaysMs[failures++])
            }
        }
    }

    private suspend fun fetchOnce(onProgress: (Long) -> Unit) {
        if (part.length() > model.bytes) part.delete()
        val start = part.length()
        val connection = open(start)
        coroutineScope {
            // On Android this ends a blocked read as soon as the person taps Pause.
            // Desktop Java may instead wait for the read timeout.
            val closer = launch(Dispatchers.IO) {
                try {
                    awaitCancellation()
                } finally {
                    connection.disconnect()
                }
            }
            try {
                val append = when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_PARTIAL -> true
                    HttpURLConnection.HTTP_OK -> false
                    HTTP_RANGE_NOT_SATISFIABLE -> {
                        part.delete()
                        throw IOException("The server could not resume the download")
                    }
                    in 500..599, HTTP_TOO_MANY_REQUESTS -> throw IOException("The download server is busy (error $code)")
                    else -> throw DownloadException("The download server refused (error $code)")
                }
                val free = target.absoluteFile.parentFile.usableSpace
                val needed = model.bytes - (if (append) start else 0) + SPARE_BYTES
                if (free < needed) {
                    throw DownloadException("Not enough space. Free up about ${needed / 1_000_000} MB, then try again.")
                }
                var done = if (append) start else 0L
                connection.inputStream.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            done += count
                            if (done > model.bytes) throw IOException("The server sent too much data")
                            onProgress(done)
                        }
                        output.fd.sync()
                    }
                }
            } finally {
                closer.cancel()
            }
        }
    }

    /** Follows redirects by hand so the Range header is always sent to the server that has the file. */
    private fun open(start: Long): HttpURLConnection {
        var url = URL(model.url)
        repeat(MAX_REDIRECTS) {
            val connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 15_000
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "model-downloader")
                if (start > 0) setRequestProperty("Range", "bytes=$start-")
            }
            if (connection.responseCode !in 300..399) return connection
            val next = connection.getHeaderField("Location") ?: throw DownloadException("The download link is broken")
            connection.disconnect()
            val from = url
            url = URL(from, next)
            if (from.protocol == "https" && url.protocol != "https") throw DownloadException("The download link is not secure")
        }
        throw DownloadException("The download link redirected too many times")
    }

    companion object {
        private const val HTTP_RANGE_NOT_SATISFIABLE = 416
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val MAX_REDIRECTS = 6
        /** Room for the speed-up cache the AI builds the first time it loads. */
        const val SPARE_BYTES = 500_000_000L

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
