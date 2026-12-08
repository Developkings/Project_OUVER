package org.ouver.app.model

import org.ouver.core.model.Fetcher
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * A tiny HTTP/1.0 server on the loopback address for model download tests (M12d), serving fixed
 * bytes per path. A "slow" path sends small chunks with a pause, so a test can cancel mid-download.
 *
 * [fetcher] talks to it over a plain socket: the app's own fetcher allows HTTPS only, and Android
 * refuses clear-text HTTP through HttpURLConnection, so tests bring their own (the handout's "local
 * HTTP server fetcher").
 */
class TestModelServer : AutoCloseable {
    private class Item(val bytes: ByteArray, val slow: Boolean)

    private val items = mutableMapOf<String, Item>()
    private val socket = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
    private val port = socket.localPort

    @Volatile private var open = true

    init {
        thread(isDaemon = true, name = "test-model-server") {
            while (open) {
                val client = try { socket.accept() } catch (e: IOException) { break }
                thread(isDaemon = true) { answer(client) }
            }
        }
    }

    fun serve(path: String, bytes: ByteArray, slow: Boolean = false) = synchronized(items) { items[path] = Item(bytes, slow) }

    fun url(path: String) = "http://127.0.0.1:$port$path"

    private fun answer(client: Socket) = client.use { c ->
        try {
            val request = readLine(c.getInputStream())
            while (readLine(c.getInputStream()).isNotEmpty()) Unit // headers
            val path = request.split(' ').getOrNull(1) ?: ""
            val item = synchronized(items) { items[path] }
            val out = c.getOutputStream()
            if (item == null) {
                out.write("HTTP/1.0 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                return@use
            }
            out.write("HTTP/1.0 200 OK\r\nContent-Length: ${item.bytes.size}\r\n\r\n".toByteArray())
            val chunk = if (item.slow) SLOW_CHUNK else item.bytes.size
            var i = 0
            while (i < item.bytes.size) {
                val n = minOf(chunk, item.bytes.size - i)
                out.write(item.bytes, i, n)
                out.flush()
                i += n
                if (item.slow) Thread.sleep(SLOW_PAUSE_MS)
            }
        } catch (e: IOException) {
            // The client went away (a cancelled download): nothing to do.
        } catch (e: InterruptedException) {
            Unit
        }
    }

    override fun close() {
        open = false
        socket.close()
    }

    /** GET over a plain socket; returns the body after the headers, or throws on a status other than 200. */
    val fetcher = Fetcher { url ->
        val path = url.substringAfter("127.0.0.1:$port")
        val s = Socket(InetAddress.getLoopbackAddress(), port)
        s.getOutputStream().write("GET $path HTTP/1.0\r\nHost: 127.0.0.1\r\n\r\n".toByteArray())
        val input = s.getInputStream()
        val status = readLine(input)
        while (readLine(input).isNotEmpty()) Unit
        if (!status.contains(" 200 ")) {
            s.close()
            throw IOException(status)
        }
        object : InputStream() {
            override fun read() = input.read()
            override fun read(b: ByteArray, off: Int, len: Int) = input.read(b, off, len)
            override fun close() = s.close()
        }
    }

    companion object {
        private const val SLOW_CHUNK = 16 * 1024
        private const val SLOW_PAUSE_MS = 30L

        private fun readLine(input: InputStream): String {
            val line = StringBuilder()
            while (true) {
                val b = input.read()
                if (b < 0 || b == '\n'.code) break
                if (b != '\r'.code) line.append(b.toChar())
            }
            return line.toString()
        }

        /** A zip shaped like a Vosk model: one top folder with a config and a data file of [dataBytes] random bytes. */
        fun modelZip(top: String, dataBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry("$top/conf/model.conf"))
                zip.write("--sample-frequency=16000\n".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("$top/am/final.mdl"))
                zip.write(Random(top.hashCode()).nextBytes(dataBytes))
                zip.closeEntry()
            }
            return out.toByteArray()
        }

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
