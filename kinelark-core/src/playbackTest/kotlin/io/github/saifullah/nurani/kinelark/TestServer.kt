package io.github.saifullah.nurani.kinelark

import kotlin.time.TimeSource

/**
 * A small HTTP server for the tests, so they need no network.
 *
 * - `/media/...` serves the test videos and supports range requests
 * - `/private/...` does the same, but only with the header `X-Token: secret`
 * - `/status/404` answers with that status
 * - `/live.m3u8` is a live stream with a window of 20 seconds
 */
internal class TestServer {

    data class Request(val path: String, val headers: Map<String, String>)

    private val requestLog = mutableListOf<Request>()
    private val started = TimeSource.Monotonic.markNow()

    /** When false, every connection is closed without an answer. */
    var isOnline = true

    private val sockets = SocketServer(::respond)
    val url: String = "http://127.0.0.1:${sockets.port}"

    val requests: List<Request> get() = locked { requestLog.toList() }

    fun clearLog() = locked { requestLog.clear() }

    fun close() = sockets.close()

    private fun <T> locked(block: () -> T): T = withTestLock(block)

    private fun respond(head: String): ByteArray? {
        val lines = head.split("\r\n")
        val path = lines.first().split(' ').getOrNull(1) ?: return null
        val headers = lines.drop(1).filter { ':' in it }.associate {
            it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim()
        }
        locked { requestLog += Request(path, headers) }
        if (!isOnline) return null
        return when {
            path.startsWith("/status/") -> response(path.substringAfterLast('/').toInt())
            path == "/live.m3u8" -> response(200, livePlaylist().encodeToByteArray(), "application/vnd.apple.mpegurl")
            path.startsWith("/private/") && headers["x-token"] != "secret" -> response(403)
            else -> file(path.removePrefix("/private/").removePrefix("/media/").substringBefore('?'), headers["range"])
        }
    }

    private fun file(name: String, range: String?): ByteArray {
        val bytes = readTestMedia(name) ?: return response(404)
        val type = when (name.substringAfterLast('.')) {
            "mp4", "m4s" -> "video/mp4"
            "m4a" -> "audio/mp4"
            "m3u8" -> "application/vnd.apple.mpegurl"
            "ts" -> "video/mp2t"
            "mpd" -> "application/dash+xml"
            "vtt" -> "text/vtt"
            else -> "application/octet-stream"
        }
        val (from, to) = Regex("""bytes=(\d+)-(\d*)""").find(range.orEmpty())?.destructured
            ?.let { (from, to) -> from.toInt() to (to.toIntOrNull() ?: bytes.lastIndex).coerceAtMost(bytes.lastIndex) }
            ?: return response(200, bytes, type)
        if (from > to) return response(416)
        return response(206, bytes.copyOfRange(from, to + 1), type, "Content-Range: bytes $from-$to/${bytes.size}\r\n")
    }

    private fun livePlaylist(): String = buildString {
        val first = started.elapsedNow().inWholeSeconds / 2
        append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:2\n#EXT-X-MEDIA-SEQUENCE:$first\n")
        for (segment in first until first + 10) append("#EXTINF:2.0,\n/media/live/$segment.ts\n")
    }

    private fun response(status: Int, body: ByteArray = ByteArray(0), type: String = "text/plain", extra: String = ""): ByteArray {
        val head = "HTTP/1.1 $status Status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "Accept-Ranges: bytes\r\nETag: \"1\"\r\nConnection: close\r\n$extra\r\n"
        return head.encodeToByteArray() + body
    }
}

/** Accepts connections on a free port of 127.0.0.1. [respond] gets the request head, and null closes the connection. */
internal expect class SocketServer(respond: (String) -> ByteArray?) {
    val port: Int
    fun close()
}

internal expect fun <T> withTestLock(block: () -> T): T

/** Reads a file from `testmedia/media`. */
internal expect fun readTestMedia(name: String): ByteArray?

/** A path that the player can open. */
internal expect fun testMediaPath(name: String): String

/** Runs [block] on the main thread while the main loop keeps going. */
internal expect fun runOnPlayerThread(block: suspend () -> Unit)
