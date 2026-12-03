package com.gitpusher.app.core

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private const val MIN_SPLIT = 1L shl 20
private const val MAX_FAILURES = 8

private class Piece(@Volatile var next: Long, val end: Long)

/**
 * Downloads one file into [part]: in four ranges when the server allows it, resuming after a lost
 * connection. The same object can [run] again after a failure and continues where it stopped.
 */
class Fetch(val part: File, private val timeout: Int = 30_000, private val pause: Long = 1000) {
    @Volatile private var cancelled = false
    private val open: MutableSet<HttpURLConnection> = ConcurrentHashMap.newKeySet()
    private var pieces: List<Piece> = emptyList()
    private var url = ""

    @Volatile var total = -1L
        private set
    @Volatile var done = 0L
        private set

    fun cancel() {
        cancelled = true
        // Closing a socket may touch the network, which Android forbids on the main thread.
        Thread { open.forEach { runCatching { it.disconnect() } } }.start()
    }

    private fun check() { if (cancelled) throw IOException("Stopped") }

    private fun connect(from: Long, to: Long?): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("Accept-Encoding", "identity")
        c.setRequestProperty("User-Agent", "GitGoUp")
        if (to != null) c.setRequestProperty("Range", "bytes=$from-$to")
        open.add(c)
        return c
    }

    private fun close(c: HttpURLConnection) { open.remove(c); c.disconnect() }

    private fun wait(failures: Int) {
        val until = System.currentTimeMillis() + minOf(failures, 5) * pause
        while (System.currentTimeMillis() < until) { check(); Thread.sleep(50) }
        check()
    }

    /** Blocking. [address] is asked again for a fresh link; [progress] is called on this thread. */
    fun run(address: () -> String, progress: (done: Long, total: Long) -> Unit) {
        cancelled = false
        url = address()
        val size = probe(address)
        if (size <= 0) { whole(progress); return }
        if (size != total || pieces.isEmpty() || part.length() != size) {
            total = size
            val count = if (size >= MIN_SPLIT) 4 else 1
            pieces = (0 until count).map { Piece(size * it / count, size * (it + 1) / count) }
            RandomAccessFile(part, "rw").use { it.setLength(size) }
            done = 0
        }
        var failure: Throwable? = null
        val workers = pieces.filter { it.next < it.end }.map { piece ->
            Thread {
                try {
                    download(piece, address)
                } catch (e: Throwable) {
                    synchronized(this) { if (failure == null && !cancelled) failure = e }
                    cancel() // one piece gave up: stop the others, their progress is kept
                }
            }.apply { start() }
        }
        while (workers.any { it.isAlive }) {
            workers.firstOrNull { it.isAlive }?.join(500)
            done = total - pieces.sumOf { it.end - it.next }
            progress(done, total)
        }
        done = total - pieces.sumOf { it.end - it.next }
        failure?.let { throw it }
        check()
        if (done != total) throw IOException("Incomplete download")
    }

    /** The file size when ranges are supported, otherwise -1. */
    private fun probe(address: () -> String): Long {
        var failures = 0
        while (true) {
            check()
            var c: HttpURLConnection? = null
            try {
                c = connect(0, 0)
                val code = c.responseCode
                if (code == 206) return c.getHeaderField("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1
                if (code == 200 || code == 416) return -1
                throw IOException("HTTP $code")
            } catch (e: IOException) {
                check()
                if (++failures >= 3) throw e
                wait(failures)
                url = address()
            } finally {
                c?.let(::close)
            }
        }
    }

    private fun download(piece: Piece, address: () -> String) {
        var failures = 0
        RandomAccessFile(part, "rw").use { file ->
            val buffer = ByteArray(256 * 1024)
            while (piece.next < piece.end) {
                check()
                val before = piece.next
                var c: HttpURLConnection? = null
                try {
                    c = connect(piece.next, piece.end - 1)
                    val code = c.responseCode
                    // A signed link expires after a while.
                    if (code == 401 || code == 403) { synchronized(this) { url = address() }; throw IOException("HTTP $code") }
                    if (code != 206 || c.getHeaderField("Content-Range")?.startsWith("bytes ${piece.next}-") != true) throw IOException("HTTP $code")
                    val input = c.inputStream
                    file.seek(piece.next)
                    while (piece.next < piece.end) {
                        check()
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), piece.end - piece.next).toInt())
                        if (read < 0) throw IOException("Connection closed early")
                        file.write(buffer, 0, read)
                        piece.next += read
                    }
                } catch (e: IOException) {
                    check()
                    // Only failures in a row without any new data count.
                    failures = if (piece.next > before) 1 else failures + 1
                    if (failures >= MAX_FAILURES) throw e
                    wait(failures)
                } finally {
                    c?.let(::close)
                }
            }
        }
    }

    /** For servers without ranges: one stream, from the beginning each time. */
    private fun whole(progress: (Long, Long) -> Unit) {
        pieces = emptyList()
        done = 0
        val c = connect(0, null)
        try {
            if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode}")
            total = c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1
            part.outputStream().use { out ->
                val buffer = ByteArray(256 * 1024)
                var shown = 0L
                while (true) {
                    check()
                    val read = c.inputStream.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    done += read
                    if (System.currentTimeMillis() - shown >= 500) { shown = System.currentTimeMillis(); progress(done, total) }
                }
            }
            if (total >= 0 && done != total) throw IOException("Incomplete download")
        } finally {
            close(c)
        }
    }
}
