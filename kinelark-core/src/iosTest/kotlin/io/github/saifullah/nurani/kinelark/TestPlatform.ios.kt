@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class, ExperimentalCoroutinesApi::class)

package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.toByteArray
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDefaultRunLoopMode
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSRunLoop
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.dateWithTimeIntervalSinceNow
import platform.Foundation.runMode
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.posix.AF_INET
import platform.posix.INADDR_LOOPBACK
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_NOSIGPIPE
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getenv
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar


private val mediaFolder: String =
    getenv("KINELARK_TEST_MEDIA")?.toKString() ?: error("KINELARK_TEST_MEDIA is not set")

internal actual fun testMediaPath(name: String): String = "$mediaFolder/$name"

internal actual fun readTestMedia(name: String): ByteArray? = NSData.dataWithContentsOfFile(testMediaPath(name))?.toByteArray()

private val lock = NSRecursiveLock()

internal actual fun <T> withTestLock(block: () -> T): T {
    lock.lock()
    return try {
        block()
    } finally {
        lock.unlock()
    }
}

internal actual fun runOnPlayerThread(block: suspend () -> Unit) {
    val scope = MainScope()
    val job = scope.async { block() }
    while (!job.isCompleted) {
        NSRunLoop.mainRunLoop.runMode(NSDefaultRunLoopMode, beforeDate = NSDate.dateWithTimeIntervalSinceNow(0.01))
    }
    scope.cancel()
    job.getCompletionExceptionOrNull()?.let { throw it }
}

internal actual class SocketServer actual constructor(private val respond: (String) -> ByteArray?) {

    private val listener = socket(AF_INET, SOCK_STREAM, 0)
    actual val port: Int

    init {
        port = memScoped {
            val address = alloc<sockaddr_in>()
            address.sin_family = AF_INET.toUByte()
            address.sin_port = 0u
            address.sin_addr.s_addr = swap(INADDR_LOOPBACK)
            check(bind(listener, address.ptr.reinterpret(), sizeOf<sockaddr_in>().toUInt()) == 0) { "bind failed" }
            check(listen(listener, 64) == 0) { "listen failed" }
            val size = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().toUInt() }
            getsockname(listener, address.ptr.reinterpret(), size.ptr)
            ((address.sin_port.toInt() and 0xFF) shl 8) or (address.sin_port.toInt() shr 8)
        }
        inBackground {
            while (true) {
                val connection = accept(listener, null, null)
                if (connection < 0) break
                inBackground { serve(connection) }
            }
        }
    }

    actual fun close() {
        close(listener)
    }

    private fun serve(connection: Int) {
        memScoped {
            val on = alloc<IntVar>().apply { value = 1 }
            setsockopt(connection, SOL_SOCKET, SO_NOSIGPIPE, on.ptr, sizeOf<IntVar>().toUInt())
        }
        val buffer = ByteArray(8_192)
        val head = StringBuilder()
        while ("\r\n\r\n" !in head) {
            val count = buffer.usePinned { recv(connection, it.addressOf(0), buffer.size.toULong(), 0) }.toInt()
            if (count <= 0) break
            head.append(buffer.decodeToString(0, count))
        }
        if ("\r\n\r\n" in head) {
            val bytes = respond(head.substring(0, head.indexOf("\r\n\r\n")))
            if (bytes != null) {
                bytes.usePinned {
                    var sent = 0
                    while (sent < bytes.size) {
                        val count = send(connection, it.addressOf(sent), (bytes.size - sent).toULong(), 0).toInt()
                        if (count <= 0) break
                        sent += count
                    }
                }
            }
        }
        close(connection)
    }

    private fun inBackground(block: () -> Unit) =
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.toLong(), 0u), block)

    private fun swap(value: UInt): UInt =
        (value shr 24) or ((value shr 8) and 0xFF00u) or ((value shl 8) and 0xFF0000u) or (value shl 24)
}
