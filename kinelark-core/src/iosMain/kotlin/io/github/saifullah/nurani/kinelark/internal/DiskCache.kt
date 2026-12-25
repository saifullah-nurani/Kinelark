@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package io.github.saifullah.nurani.kinelark.internal

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreCrypto.CC_SHA256
import platform.CoreCrypto.CC_SHA256_DIGEST_LENGTH
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileHandle
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.fileHandleForUpdatingAtPath
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeData
import platform.Foundation.writeToFile
import platform.darwin.dispatch_queue_create

/**
 * Video files on disk, each with a small text file that says which parts are there.
 *
 * Everything runs on [queue], so no locks are needed.
 */
internal object DiskCache {

    val queue = dispatch_queue_create("io.github.saifullah.nurani.kinelark.cache", null)

    private val files = NSFileManager.defaultManager
    private val folder =
        (NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).first() as String) + "/kinelark"
    private val open = mutableMapOf<String, Entry>()
    private var limit: Long? = null

    /** Players that show the same video share one entry. Pair each call with [close]. */
    fun open(url: String, maxBytes: Long): Entry {
        // The first player decides.
        if (limit == null) limit = maxBytes
        val key = sha256(url)
        val entry = open.getOrPut(key) {
            files.createDirectoryAtPath(folder, withIntermediateDirectories = true, attributes = null, error = null)
            Entry(key)
        }
        entry.users++
        trim()
        return entry
    }

    fun close(entry: Entry) {
        entry.save()
        if (--entry.users > 0) return
        entry.closeFile()
        open.remove(entry.key)
        trim()
    }

    fun sizeBytes(): Long = keysOnDisk().sumOf { (open[it] ?: Entry(it)).ranges.size }

    fun clear() {
        open.values.forEach { it.reset() }
        keysOnDisk().forEach(::delete)
    }

    /** Removes the videos that were used longest ago, but never one that is open. */
    private fun trim() {
        val maxBytes = limit ?: return
        val sizes = keysOnDisk().associateWith { (open[it] ?: Entry(it)).ranges.size }
        var total = sizes.values.sum()
        for (key in sizes.keys.filter { it !in open }.sortedBy(::lastUsed)) {
            if (total <= maxBytes) return
            total -= sizes.getValue(key)
            delete(key)
        }
    }

    private fun keysOnDisk(): List<String> = files.contentsOfDirectoryAtPath(folder, error = null).orEmpty()
        .mapNotNull { (it as? String)?.takeIf { name -> name.endsWith(".info") }?.removeSuffix(".info") }

    private fun lastUsed(key: String): Double =
        (files.attributesOfItemAtPath("$folder/$key.info", error = null)?.get(NSFileModificationDate) as? NSDate)
            ?.timeIntervalSince1970 ?: 0.0

    private fun delete(key: String) {
        files.removeItemAtPath("$folder/$key.info", error = null)
        files.removeItemAtPath("$folder/$key.data", error = null)
    }

    private fun sha256(text: String): String {
        val input = text.encodeToByteArray()
        val digest = UByteArray(CC_SHA256_DIGEST_LENGTH)
        input.usePinned { source ->
            digest.usePinned { CC_SHA256(source.addressOf(0), input.size.toUInt(), it.addressOf(0)) }
        }
        return digest.joinToString("") { it.toString(16).padStart(2, '0') }
    }

    class Entry(val key: String) {
        var users = 0

        /** Total size of the video, or null before the server told it. */
        var length: Long? = null
            private set
        var contentType: String? = null
            private set
        val ranges: ByteRanges

        private val infoPath = "$folder/$key.info"
        private val dataPath = "$folder/$key.data"
        private var file: NSFileHandle? = null
        private var unsavedBytes = 0L

        init {
            val lines = NSData.dataWithContentsOfFile(infoPath)?.toByteArray()?.decodeToString()?.split('\n').orEmpty()
            val length = lines.getOrNull(0)?.toLongOrNull()
            // The system may delete either file when the device runs low on space.
            if (length != null && files.fileExistsAtPath(dataPath)) {
                this.length = length
                contentType = lines.getOrNull(1)?.ifBlank { null }
                ranges = ByteRanges.parse(lines.getOrNull(2).orEmpty())
            } else {
                ranges = ByteRanges()
            }
        }

        fun describe(length: Long, contentType: String?) {
            // Another size means that the video behind the address changed.
            if (this.length != null && this.length != length) reset()
            this.length = length
            this.contentType = contentType
        }

        fun read(offset: Long, count: Long): NSData? {
            val file = openFile() ?: return null
            if (!file.seekToOffset(offset.toULong(), error = null)) return null
            return file.readDataUpToLength(count.toULong(), error = null)?.takeIf { it.length > 0uL }
        }

        /** Playback goes on without the cache when the disk is full. */
        fun write(offset: Long, data: NSData) {
            val file = openFile() ?: return
            if (!file.seekToOffset(offset.toULong(), error = null) || !file.writeData(data, error = null)) return
            ranges.add(offset, offset + data.length.toLong())
            unsavedBytes += data.length.toLong()
            if (unsavedBytes > SAVE_EVERY_BYTES) save()
        }

        fun save() {
            unsavedBytes = 0
            val length = length ?: return
            "$length\n${contentType.orEmpty()}\n$ranges".encodeToByteArray().toNSData().writeToFile(infoPath, atomically = true)
        }

        fun reset() {
            ranges.clear()
            length = null
            contentType = null
            closeFile()
            delete(key)
        }

        fun closeFile() {
            file?.closeAndReturnError(null)
            file = null
        }

        private fun openFile(): NSFileHandle? {
            file?.let { return it }
            if (!files.fileExistsAtPath(dataPath)) files.createFileAtPath(dataPath, contents = null, attributes = null)
            return NSFileHandle.fileHandleForUpdatingAtPath(dataPath).also { file = it }
        }
    }

    private const val SAVE_EVERY_BYTES = 1_000_000L
}
