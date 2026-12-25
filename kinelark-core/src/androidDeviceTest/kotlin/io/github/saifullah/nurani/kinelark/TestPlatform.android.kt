package io.github.saifullah.nurani.kinelark

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

private val lock = Any()

internal actual fun <T> withTestLock(block: () -> T): T = synchronized(lock) { block() }

internal actual fun readTestMedia(name: String): ByteArray? =
    TestServer::class.java.classLoader!!.getResourceAsStream("media/$name")?.use { it.readBytes() }

internal actual fun testMediaPath(name: String): String {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val file = File(context.cacheDir, "testmedia/$name")
    val bytes = readTestMedia(name) ?: return file.path
    if (!file.exists()) {
        file.parentFile!!.mkdirs()
        file.writeBytes(bytes)
    }
    return file.path
}

internal actual fun runOnPlayerThread(block: suspend () -> Unit) = runBlocking {
    withContext(Dispatchers.Main) { block() }
}

internal actual class SocketServer actual constructor(private val respond: (String) -> ByteArray?) {

    private val listener = ServerSocket(0, 64, InetAddress.getByName("127.0.0.1"))
    actual val port: Int = listener.localPort

    init {
        thread(isDaemon = true) {
            while (!listener.isClosed) {
                val connection = runCatching { listener.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { connection.use(::serve) } }
            }
        }
    }

    actual fun close() = listener.close()

    private fun serve(connection: Socket) {
        val reader = connection.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val head = generateSequence(reader::readLine).takeWhile(String::isNotEmpty).joinToString("\r\n")
        respond(head)?.let { connection.getOutputStream().apply { write(it) }.flush() }
    }
}
