@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark.internal

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.IndexSeekMap
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.mkv.MatroskaExtractor
import java.io.EOFException
import java.io.IOException
import java.util.TreeMap

/** The extractors of ExoPlayer, with [MkvExtractor] for MKV and WebM. */
internal object MkvAwareExtractors : ExtractorsFactory {

    // MkvExtractor finds the index itself. ExoPlayer gives up when a file names an index that was cut off.
    private fun factory() = DefaultExtractorsFactory().setMatroskaExtractorFlags(MatroskaExtractor.FLAG_DISABLE_SEEK_FOR_CUES)

    override fun createExtractors(): Array<Extractor> = factory().createExtractors().wrapped(canJump = true)

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        factory().createExtractors(uri, responseHeaders).wrapped(canJump(responseHeaders))

    private fun Array<Extractor>.wrapped(canJump: Boolean): Array<Extractor> =
        Array(size) { index -> this[index].let { if (it is MatroskaExtractor) MkvExtractor(it, canJump) else it } }

    /** Many servers send a file from its beginning for every request, and then each jump downloads it again. */
    private fun canJump(headers: Map<String, List<String>>): Boolean {
        if (headers.isEmpty()) return true // A local file, or one from the cache.
        val ranges = headers.entries.firstOrNull { it.key.equals("Accept-Ranges", ignoreCase = true) }?.value?.firstOrNull()
        return ranges != null && !ranges.equals("none", ignoreCase = true)
    }
}

/**
 * Lets the user seek in every MKV file.
 *
 * ExoPlayer only finds the index of a file ("Cues") when the first table of contents names it. In all other files a
 * seek starts the video again. This class reads the media with ExoPlayer and only takes over the seeking:
 *
 * 1. It follows every table of contents to the index. Many files keep the one that names it at their very end.
 * 2. Without an index, for example in a recording or half a download, it looks for the right place in the file on every
 *    seek. That takes a few short reads.
 *
 * @param canJump whether reading at another place is cheap. If not, only the index that ExoPlayer would use counts.
 */
internal class MkvExtractor(private val delegate: Extractor, private val canJump: Boolean) : Extractor {

    private lateinit var output: ExtractorOutput
    private lateinit var input: ExtractorInput

    /** What ExoPlayer said about seeking, as long as the search for something better goes on. */
    private var unseekable: SeekMap? = null
    private var search: ClusterSearch? = null
    private var searchTimeUs = C.TIME_UNSET

    /** Where [delegate] goes on after [task]. */
    private var resumePosition = 0L

    /** Reads on its own. Each value is a position where it wants to read next. */
    private var task: Iterator<Long>? = null

    /** After an unexpected end of the file [input] no longer knows its place. Then only a new request helps. */
    private var isInputLost = false

    override fun sniff(input: ExtractorInput) = delegate.sniff(input)

    override fun getSniffFailureDetails() = delegate.sniffFailureDetails

    override fun getUnderlyingImplementation(): Extractor = delegate.underlyingImplementation

    override fun init(output: ExtractorOutput) {
        this.output = output
        delegate.init(object : ForwardingExtractorOutput(output) {
            override fun seekMap(seekMap: SeekMap) {
                // Nobody can seek in a live stream, and another request would start it again.
                val isLive = input.length == UNKNOWN && seekMap.durationUs == C.TIME_UNSET
                if (seekMap.isSeekable || isLive) super.seekMap(seekMap) else unseekable = seekMap
            }
        })
    }

    override fun seek(position: Long, timeUs: Long) {
        task = null
        resumePosition = position
        searchTimeUs = if (search != null) timeUs else C.TIME_UNSET
        delegate.seek(position, timeUs)
    }

    override fun release() = delegate.release()

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        this.input = input
        if (task == null) {
            isInputLost = false
            task = when {
                searchTimeUs != C.TIME_UNSET -> findCluster(checkNotNull(search), searchTimeUs)
                unseekable != null -> findIndex()
                else -> null
            }
        }
        task?.let { task ->
            try {
                if (task.hasNext()) {
                    seekPosition.position = task.next()
                    return Extractor.RESULT_SEEK
                }
            } catch (e: IOException) {
                this.task = null // ExoPlayer reads again after an error. Then the task starts from the beginning.
                throw e
            }
            this.task = null
        }
        val result = try {
            delegate.read(input, seekPosition)
        } finally {
            resumePosition = input.position // After an error, too: ExoPlayer goes on from here.
        }
        if (result == Extractor.RESULT_SEEK) resumePosition = seekPosition.position
        if (result == Extractor.RESULT_END_OF_INPUT) {
            // There is almost nothing in this file, so an index would not help.
            unseekable?.let(output::seekMap)
            unseekable = null
        }
        return result
    }

    private fun findIndex() = iterator {
        val old = checkNotNull(unseekable)
        val new = untilEndOfFile { readIndex(old.durationUs) }
        search = new as? ClusterSearch
        unseekable = null
        output.seekMap(new ?: old)
        goTo(resumePosition)
    }

    private fun findCluster(search: ClusterSearch, timeUs: Long) = iterator {
        val position = search.run { find(timeUs) }
        delegate.seek(position, timeUs)
        goTo(position)
        searchTimeUs = C.TIME_UNSET
    }

    private suspend fun SequenceScope<Long>.readIndex(durationUs: Long): SeekMap? {
        val length = input.length
        val canJump = canJump && length != UNKNOWN
        val header = readHeader() ?: return null

        val seen = mutableSetOf<Long>()
        while (canJump && header.cues < 0 && header.contents.isNotEmpty()) {
            val position = header.contents.removeFirst()
            if (seen.add(position)) readElement(position, ID_SEEK_HEAD)?.let { readContents(it, header) }
        }
        if (header.videoTrack == 0L && header.tracks >= 0) readElement(header.tracks, ID_TRACKS)?.let { readTracks(it, header) }
        val cues = if (header.cues >= 0) readElement(header.cues, ID_CUES) else null

        val search = if (canJump) ClusterSearch(header, length) else null
        val duration = if (durationUs == C.TIME_UNSET && search != null) search.run { findEnd() } else durationUs
        return cues?.toSeekMap(header, length, duration) ?: search?.also { it.setDurationUs(duration) }
    }

    /** Reads everything before the media. */
    private suspend fun SequenceScope<Long>.readHeader(): Header? {
        goTo(0)
        if (readId() != ID_EBML) return null
        goTo(readSize().let { input.position + it })
        if (readId() != ID_SEGMENT) return null
        readSize()
        val header = Header(segment = input.position)
        while (true) {
            val start = input.position
            val id = readId()
            val size = readSize()
            if (id == ID_CLUSTER) return header.apply { firstCluster = start }
            if (size < 0) return null
            val end = input.position + size
            when (id) {
                ID_SEEK_HEAD -> readContents(readBytes(size), header)
                ID_TRACKS -> readTracks(readBytes(size), header)
                ID_INFO -> readBytes(size).children { child, from, to ->
                    if (child == ID_TIMESTAMP_SCALE) header.timestampScale = number(from, to)
                }
            }
            goTo(end)
        }
    }

    /** The content of the element [id] at [position], or null when it is not there or not complete. */
    private suspend fun SequenceScope<Long>.readElement(position: Long, id: Int): ByteArray? = untilEndOfFile {
        goTo(position)
        if (readId() == id) readBytes(readSize()) else null
    }

    /** Reads a table of contents. */
    private fun readContents(bytes: ByteArray, header: Header) = bytes.children { entry, start, end ->
        if (entry != ID_SEEK) return@children
        var id = 0L
        var position = -1L
        children(start, end) { child, from, to ->
            when (child) {
                ID_SEEK_ID -> id = number(from, to)
                ID_SEEK_POSITION -> position = header.segment + number(from, to)
            }
        }
        when (id.toInt()) {
            ID_CUES -> header.cues = position
            ID_TRACKS -> header.tracks = position
            ID_SEEK_HEAD -> if (position >= 0) header.contents += position
        }
    }

    /** ExoPlayer plays one video of a file, usually the first one. */
    private fun readTracks(bytes: ByteArray, header: Header) = bytes.children { entry, start, end ->
        if (entry != ID_TRACK) return@children
        var number = 0L
        var type = 0L
        children(start, end) { child, from, to ->
            when (child) {
                ID_TRACK_NUMBER -> number = number(from, to)
                ID_TRACK_TYPE -> type = number(from, to)
            }
        }
        if (type == TRACK_TYPE_VIDEO && header.videoTrack == 0L) header.videoTrack = number
    }

    private fun ByteArray.toSeekMap(header: Header, length: Long, durationUs: Long): SeekMap? {
        val points = TreeMap<Long, Long>()
        val otherPoints = TreeMap<Long, Long>()
        children { cue, start, end ->
            if (cue != ID_CUE_POINT) return@children
            var time = 0L
            children(start, end) { child, from, to ->
                if (child == ID_CUE_TIME) time = number(from, to)
                if (child == ID_CUE_TRACK_POSITIONS) {
                    var track = 0L
                    var position = -1L
                    children(from, to) { id, first, last ->
                        when (id) {
                            ID_CUE_TRACK -> track = number(first, last)
                            ID_CUE_CLUSTER_POSITION -> position = header.segment + number(first, last)
                        }
                    }
                    if (position >= header.firstCluster && (length == UNKNOWN || position < length)) {
                        (if (track == header.videoTrack) points else otherPoints).putIfAbsent(header.timeUs(time), position)
                    }
                }
            }
        }
        // Only the key frames of the video are good places to start. A song has no video.
        val best = if (header.videoTrack == 0L) otherPoints else points
        if (best.isEmpty()) return null
        return IndexSeekMap(best.values.toLongArray(), best.keys.toLongArray(), durationUs)
    }

    /**
     * Finds the last key frame before a time by looking at a few places of the file. Every cluster says at what time
     * it begins, so each look halves the part of the file that is left.
     */
    private inner class ClusterSearch(private val header: Header, private val length: Long) : SeekMap {

        @Volatile
        private var durationUs = C.TIME_UNSET

        /** The clusters of earlier seeks, by the time of their key frame. */
        private val known = TreeMap<Long, Long>().apply { put(0, header.firstCluster) }

        override fun isSeekable() = true

        override fun getDurationUs() = durationUs

        fun setDurationUs(value: Long) {
            durationUs = value
        }

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val floor = synchronized(known) { known.floorEntry(timeUs)?.value } ?: header.firstCluster
            return SeekMap.SeekPoints(SeekPoint(timeUs, floor))
        }

        suspend fun SequenceScope<Long>.find(timeUs: Long): Long {
            var (lowTime, low) = synchronized(known) { known.floorEntry(timeUs)?.toPair() } ?: (0L to header.firstCluster)
            val ceiling = synchronized(known) { known.higherEntry(timeUs)?.toPair() }
            var highTime = ceiling?.first ?: durationUs
            var high = ceiling?.second ?: length
            var isGuess = true
            while (high - low > 1 && timeUs - lowTime > CLOSE_ENOUGH_US) {
                val middle = when {
                    high - low <= SHORT_DISTANCE -> low + 1
                    // The first guess is right for a video with an even bitrate. Halving also works for all others.
                    isGuess && highTime > timeUs -> {
                        val share = (timeUs - lowTime).toDouble() / (highTime - lowTime)
                        (low + ((high - low) * share).toLong() - SHORT_DISTANCE / 2).coerceIn(low + 1, high - 1)
                    }
                    else -> low + (high - low) / 2
                }
                isGuess = !isGuess
                val cluster = nextCluster(middle, high)
                if (cluster != null) synchronized(known) { known.put(cluster.timeUs, cluster.position) }
                if (cluster != null && cluster.timeUs <= timeUs) {
                    low = cluster.position
                    lowTime = cluster.timeUs
                } else {
                    if (middle == low + 1) break
                    high = middle
                    if (cluster != null) highTime = cluster.timeUs
                }
            }
            return low
        }

        /** The time of the last picture or sound. Recordings often do not say how long they are. */
        suspend fun SequenceScope<Long>.findEnd(): Long {
            var end = C.TIME_UNSET
            var limit = length
            for (distance in END_DISTANCES) {
                val start = maxOf(header.firstCluster, length - distance)
                var from = start
                while (true) {
                    val cluster = nextCluster(from, limit, untilEnd = true) ?: break
                    end = maxOf(end, cluster.endUs)
                    from = maxOf(input.position, cluster.position + 1)
                }
                if (end != C.TIME_UNSET || start == header.firstCluster) break
                limit = start
            }
            return end
        }

        /**
         * Reads on from [from] to the next cluster with a key frame that begins before [limit]. With [untilEnd] it
         * takes any cluster and reads all of it.
         */
        private suspend fun SequenceScope<Long>.nextCluster(from: Long, limit: Long, untilEnd: Boolean = false): Cluster? {
            goTo(from)
            while (goToClusterId(limit)) {
                val cluster = Cluster(input.position)
                untilEndOfFile {
                    readId()
                    val size = readSize()
                    readCluster(cluster, if (size < 0) length else minOf(length, input.position + size), untilEnd)
                }
                if (cluster.keyFrame != null || untilEnd && cluster.lastBlock != null) return cluster
            }
            return null
        }

        private suspend fun SequenceScope<Long>.readCluster(cluster: Cluster, end: Long, untilEnd: Boolean) {
            var isFirst = true
            while (input.position < end) {
                val id = peekId()
                // This is either the next cluster, or a part of a picture that only looked like a cluster.
                if (id !in if (isFirst) FIRST_IN_CLUSTER else IN_CLUSTER) return
                isFirst = false
                readId()
                val size = readSize()
                if (size < 0) return
                val next = input.position + size
                when (id) {
                    ID_TIMESTAMP -> cluster.time = readBytes(size).run { number(0, this.size) }
                    ID_SIMPLE_BLOCK -> readBlock(cluster, isKeyFrame = null)
                    ID_BLOCK_GROUP -> readBlockGroup(cluster, next)
                }
                if (cluster.keyFrame != null && !untilEnd) return
                goTo(next)
            }
        }

        private suspend fun SequenceScope<Long>.readBlockGroup(cluster: Cluster, end: Long) {
            var block: ByteArray? = null
            var isKeyFrame = true
            while (input.position < end) {
                val id = readId()
                val size = readSize()
                if (size < 0) return
                val next = input.position + size
                if (id == ID_BLOCK) block = readBytes(BLOCK_HEADER_SIZE)
                if (id == ID_REFERENCE_BLOCK) isKeyFrame = false
                goTo(next)
            }
            block?.let { addBlock(cluster, it, isKeyFrame) }
        }

        private fun readBlock(cluster: Cluster, isKeyFrame: Boolean?) =
            addBlock(cluster, readBytes(BLOCK_HEADER_SIZE), isKeyFrame)

        private fun addBlock(cluster: Cluster, block: ByteArray, isKeyFrame: Boolean?) {
            val trackSize = vintSize(block[0])
            if (trackSize > 2) return
            val track = block.vint(0, trackSize)
            val time = cluster.time + ((block[trackSize].toInt() shl 8) or (block[trackSize + 1].toInt() and 0xFF))
            val isKey = isKeyFrame ?: (block[trackSize + 2].toInt() and 0x80 != 0)
            cluster.lastBlock = maxOf(cluster.lastBlock ?: 0, time)
            if (cluster.keyFrame == null && isKey && (header.videoTrack == 0L || track == header.videoTrack)) cluster.keyFrame = time
        }

        private inner class Cluster(val position: Long) {
            var time = 0L
            var keyFrame: Long? = null
            var lastBlock: Long? = null
            val timeUs get() = header.timeUs(checkNotNull(keyFrame))
            val endUs get() = header.timeUs(checkNotNull(lastBlock))
        }
    }

    /** @param segment the place from which the file counts its positions */
    private class Header(val segment: Long) {
        var firstCluster = -1L
        var cues = -1L
        var tracks = -1L

        /** Where other tables of contents are. */
        val contents = ArrayDeque<Long>()
        var timestampScale = 1_000_000L

        /** 0 in a file without a video. */
        var videoTrack = 0L

        fun timeUs(time: Long) = time * timestampScale / 1000
    }

    // region Reading

    /** Returns null when the file ends too early. Half a download can end anywhere. */
    private inline fun <T> untilEndOfFile(read: () -> T): T? = try {
        read()
    } catch (_: EOFException) {
        isInputLost = true
        null
    }

    private suspend fun SequenceScope<Long>.goTo(position: Long) {
        val distance = position - input.position
        val end = if (input.length == UNKNOWN) Long.MAX_VALUE else input.length
        when {
            !isInputLost && distance in 0..SHORT_DISTANCE && position <= end -> input.skipFully(distance.toInt())
            position >= end -> throw EOFException() // A server would answer such a request with an error.
            else -> {
                yield(position)
                isInputLost = false
            }
        }
    }

    /** Skips to the next bytes that look like the start of a cluster. Returns false when there are none before [limit]. */
    private fun goToClusterId(limit: Long): Boolean {
        val bytes = ByteArray(SCAN_SIZE)
        while (input.position < limit) {
            input.resetPeekPosition()
            var count = 0
            while (count < bytes.size) {
                val read = input.peek(bytes, count, bytes.size - count)
                if (read == C.RESULT_END_OF_INPUT) break
                count += read
            }
            input.resetPeekPosition()
            for (index in 0..count - 4) {
                if (bytes[index] == 0x1F.toByte() && bytes.number(index, index + 4) == ID_CLUSTER.toLong()) {
                    input.skipFully(index)
                    return input.position < limit
                }
            }
            if (count < bytes.size) return false
            input.skipFully(count - 3)
        }
        return false
    }

    /** The id of the next element, which stays unread. 0 when the next bytes cannot be one. */
    private fun peekId(): Int {
        val bytes = ByteArray(4)
        input.resetPeekPosition()
        input.peekFully(bytes, 0, 1)
        val size = vintSize(bytes[0])
        if (size <= bytes.size) input.peekFully(bytes, 1, size - 1)
        input.resetPeekPosition()
        return if (size <= bytes.size) bytes.number(0, size).toInt() else 0
    }

    private fun readId(): Int {
        val id = peekId()
        input.skipFully(maxOf(1, (Int.SIZE_BITS + 7 - Integer.numberOfLeadingZeros(id)) / 8))
        return id
    }

    /** The size of an element, or -1 when the file does not say it. */
    private fun readSize(): Long {
        val first = readBytes(1)
        val size = vintSize(first[0])
        if (size > 8) return -1
        val value = (first + readBytes(size - 1L)).vint(0, size)
        return if (value == (1L shl 7 * size) - 1) -1 else value
    }

    private fun readBytes(size: Long): ByteArray {
        if (size !in 0..MAX_ELEMENT_SIZE) throw EOFException("An element of $size bytes")
        return ByteArray(size.toInt()).also { input.readFully(it, 0, it.size) }
    }

    // endregion

    private companion object {
        const val UNKNOWN = C.LENGTH_UNSET.toLong()

        const val MAX_ELEMENT_SIZE = 32L * 1024 * 1024
        const val BLOCK_HEADER_SIZE = 5L
        const val SCAN_SIZE = 64 * 1024

        /** Reading this far is faster than a new request to a server. */
        const val SHORT_DISTANCE = 512L * 1024

        /** Where to look for the last cluster. Only videos with a very high bitrate have clusters of more than 8 MB. */
        val END_DISTANCES = longArrayOf(8L * 1024 * 1024, 64L * 1024 * 1024)
        const val CLOSE_ENOUGH_US = 500_000L

        const val TRACK_TYPE_VIDEO = 1L

        const val ID_EBML = 0x1A45DFA3
        const val ID_SEGMENT = 0x18538067
        const val ID_SEEK_HEAD = 0x114D9B74
        const val ID_SEEK = 0x4DBB
        const val ID_SEEK_ID = 0x53AB
        const val ID_SEEK_POSITION = 0x53AC
        const val ID_INFO = 0x1549A966
        const val ID_TIMESTAMP_SCALE = 0x2AD7B1
        const val ID_TRACKS = 0x1654AE6B
        const val ID_TRACK = 0xAE
        const val ID_TRACK_NUMBER = 0xD7
        const val ID_TRACK_TYPE = 0x83
        const val ID_CUES = 0x1C53BB6B
        const val ID_CUE_POINT = 0xBB
        const val ID_CUE_TIME = 0xB3
        const val ID_CUE_TRACK_POSITIONS = 0xB7
        const val ID_CUE_TRACK = 0xF7
        const val ID_CUE_CLUSTER_POSITION = 0xF1
        const val ID_CLUSTER = 0x1F43B675
        const val ID_TIMESTAMP = 0xE7
        const val ID_SIMPLE_BLOCK = 0xA3
        const val ID_BLOCK_GROUP = 0xA0
        const val ID_BLOCK = 0xA1
        const val ID_REFERENCE_BLOCK = 0xFB
        const val ID_POSITION = 0xA7
        const val ID_PREVIOUS_SIZE = 0xAB
        const val ID_CRC = 0xBF
        const val ID_VOID = 0xEC

        val FIRST_IN_CLUSTER = setOf(ID_TIMESTAMP, ID_CRC, ID_POSITION, ID_PREVIOUS_SIZE, ID_VOID)
        val IN_CLUSTER = FIRST_IN_CLUSTER + setOf(ID_SIMPLE_BLOCK, ID_BLOCK_GROUP)

        /** How many bytes a number takes, which its first byte says. 9 for a byte that cannot start one. */
        fun vintSize(first: Byte): Int = Integer.numberOfLeadingZeros(first.toInt() and 0xFF) - 24 + 1

        fun ByteArray.number(start: Int, end: Int): Long =
            (start until end).fold(0L) { value, index -> (value shl 8) or (this[index].toLong() and 0xFF) }

        fun ByteArray.vint(start: Int, size: Int): Long = number(start, start + size) and ((1L shl 7 * size) - 1)

        /** Calls [onChild] with the id of every element between [start] and [end], and with where its content is. */
        inline fun ByteArray.children(start: Int = 0, end: Int = size, onChild: ByteArray.(id: Int, start: Int, end: Int) -> Unit) {
            var position = start
            while (position < end) {
                val idSize = vintSize(this[position])
                if (idSize > 4 || position + idSize >= end) return
                val id = number(position, position + idSize).toInt()
                position += idSize
                val sizeSize = vintSize(this[position])
                if (sizeSize > 8 || position + sizeSize > end) return
                val size = vint(position, sizeSize)
                position += sizeSize
                if (size > end - position) return
                onChild(id, position, position + size.toInt())
                position += size.toInt()
            }
        }
    }
}
