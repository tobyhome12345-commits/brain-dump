package app.braindump.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.random.Random

class ModelDownloaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val data = Random(1).nextBytes(2_000_000)
    private val ranges = mutableListOf<String?>()
    private var handler: (HttpExchange, Int) -> Unit = { exchange, _ -> send(exchange) }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        createContext("/model") { exchange ->
            val call = synchronized(ranges) { ranges += exchange.requestHeaders.getFirst("Range"); ranges.size }
            exchange.use { runCatching { handler(it, call) } }
        }
        createContext("/moved") { exchange ->
            exchange.responseHeaders.add("Location", "/model")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        start()
    }

    private val target by lazy { File(folder.root, "models/model.litertlm") }
    private val part by lazy { File(target.path + ".part") }

    @After fun stop() = server.stop(0)

    /** Sends the file like a real server; [cutAfter] drops the connection part way through. */
    private fun send(exchange: HttpExchange, cutAfter: Int? = null, honourRange: Boolean = true) {
        val from = exchange.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
            ?.takeIf { honourRange } ?: 0
        val body = data.copyOfRange(from, data.size)
        exchange.sendResponseHeaders(if (from > 0) 206 else 200, body.size.toLong())
        exchange.responseBody.write(body, 0, cutAfter ?: body.size)
        exchange.responseBody.flush()
    }

    private fun sha(bytes: ByteArray) = File(folder.root, "sha").run { writeBytes(bytes); ModelDownloader.sha256(this) }

    private fun downloader(path: String = "/model", sha: String = sha(data)) = ModelDownloader(
        RemoteModel("Test", "http://127.0.0.1:${server.address.port}$path", data.size.toLong(), sha),
        target,
        retryDelaysMs = listOf(1, 1),
    )

    private fun ModelDownloader.run() = runBlocking { withTimeout(20_000) { download({}, {}) } }

    @Test
    fun `downloads through a redirect`() {
        downloader("/moved").run()
        assertArrayEquals(data, target.readBytes())
        assertFalse(part.exists())
    }

    @Test
    fun `a dropped connection carries on where it stopped`() {
        handler = { exchange, call -> send(exchange, cutAfter = if (call == 1) 700_000 else null) }
        downloader().run()
        assertArrayEquals(data, target.readBytes())
        assertEquals(2, ranges.size)
        assertTrue(ranges[1]!!.removePrefix("bytes=").removeSuffix("-").toInt() > 0)
    }

    @Test
    fun `a dead server fails, keeps the part file, and can be resumed later`() {
        handler = { exchange, call -> if (call == 1) send(exchange, 700_000) else exchange.sendResponseHeaders(503, -1) }
        assertThrows(IOException::class.java) { downloader().run() }
        assertFalse(target.exists())
        val kept = part.length()
        assertTrue(kept > 0)
        handler = { exchange, _ -> send(exchange) }
        downloader().run()
        assertEquals("bytes=$kept-", ranges.last())
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `a server that cannot resume starts again cleanly`() {
        part.parentFile.mkdirs()
        part.writeBytes(ByteArray(500_000))
        handler = { exchange, _ -> send(exchange, honourRange = false) }
        downloader().run()
        assertArrayEquals(data, target.readBytes())
    }

    @Test
    fun `a missing file fails straight away`() {
        handler = { exchange, _ -> exchange.sendResponseHeaders(404, -1) }
        val error = assertThrows(DownloadException::class.java) { downloader().run() }
        assertTrue("404" in error.message!!)
        assertEquals(1, ranges.size)
    }

    @Test
    fun `a damaged file is never used`() {
        assertThrows(DownloadException::class.java) { downloader(sha = "0".repeat(64)).run() }
        assertFalse(target.exists())
        assertFalse(part.exists())
    }

    @Test
    fun `pausing keeps what was downloaded`() = runBlocking {
        handler = { exchange, _ ->
            exchange.sendResponseHeaders(200, data.size.toLong())
            data.asSequence().chunked(10_000).forEach {
                exchange.responseBody.write(it.toByteArray())
                exchange.responseBody.flush()
                Thread.sleep(50)
            }
        }
        val started = CompletableDeferred<Unit>()
        val job = launch(Dispatchers.Default) { downloader().download({ started.complete(Unit) }, {}) }
        withTimeout(5_000) { started.await() }
        withTimeout(3_000) { job.cancelAndJoin() }
        assertTrue(part.length() > 0)
        assertFalse(target.exists())
    }
}
