@file:androidx.annotation.OptIn(UnstableApi::class)

package io.github.saifullah.nurani.kinelark

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.test.platform.app.InstrumentationRegistry
import io.github.saifullah.nurani.kinelark.internal.MkvAwareExtractors
import io.github.saifullah.nurani.kinelark.internal.MkvExtractor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.io.EOFException
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Seeking in MKV files whose index is in an unusual place, damaged or missing. */
class MkvTest {

    private val indexed = readTestMedia("minute.mkv")!!

    @Test
    fun usesTheIndexOfANormalFile() = seeksEverywhere(indexed)

    @Test
    fun followsATableOfContentsToAnotherOne() {
        // Many films from the internet are like this. ExoPlayer alone cannot seek in them.
        val file = Mkv(indexed).withIndexNamedAtTheEnd()
        seeksEverywhere(file)
        assertTrue(Reader(file).apply { prepare() }.requests < 8)
    }

    @Test
    fun seeksWithoutAnIndex() = seeksEverywhere(Mkv(indexed).withoutIndex())

    @Test
    fun seeksInHalfADownload() {
        val clusters = Mkv(indexed).clusters()
        val half = indexed.copyOf(clusters[clusters.size / 2].last - 100) // The header still names the index.
        val reader = Reader(half)
        reader.prepare()
        assertTrue(reader.seekMap!!.isSeekable)
        reader.assertSeeks(8_000_000)
        reader.assertSeeks(1_000_000)
    }

    @Test
    fun findsThePlaceInABigFileWithFewReads() {
        val big = Mkv(indexed).withoutIndex(padding = 1_000_000)
        val reader = Reader(big)
        reader.prepare()
        for (second in listOf(41, 5, 59, 23)) {
            val before = reader.bytesRead
            val requests = reader.requests
            reader.assertSeeks(second * 1_000_000L)
            assertTrue(reader.requests - requests <= 24, "requests: ${reader.requests - requests}")
            assertTrue(reader.bytesRead - before < big.size / 3, "read ${reader.bytesRead - before} of ${big.size}")
        }
    }

    @Test
    fun findsTheLengthOfARecording() {
        val reader = Reader(Mkv(indexed).withoutIndex(withLength = false))
        reader.prepare()
        assertTrue(abs(60_000_000 - reader.seekMap!!.durationUs) < 300_000, "length ${reader.seekMap!!.durationUs}")
        reader.assertSeeks(30_000_000)
    }

    @Test
    fun aBrokenConnectionOnlyDelaysTheSearch() {
        for (failAt in 2..6) {
            val reader = Reader(Mkv(indexed).withIndexNamedAtTheEnd(), failAt)
            reader.prepare()
            assertTrue(reader.seekMap!!.isSeekable, "after an error in request $failAt")
            reader.assertSeeks(33_000_000)
        }
    }

    @Test
    fun aBrokenConnectionInTheFirstPictureLosesNothing() {
        val files = listOf(indexed, Mkv(indexed).withIndexNamedAtTheEnd(), Mkv(indexed).withoutIndex())
        for ((index, file) in files.withIndex()) {
            val expected = Reader(file).apply { prepare(); readAll() }.samples
            val start = Mkv(file).clusters().first().first
            for (byte in start - 60..start + 900 step 60) {
                val reader = Reader(file, failAtByte = byte)
                reader.prepare()
                reader.readAll()
                assertTrue(reader.seekMap!!.isSeekable, "file $index, byte $byte")
                assertEquals(expected, reader.samples, "file $index, byte $byte")
            }
        }
    }

    @Test
    fun aLiveStreamIsOnlyRequestedOnce() {
        val reader = Reader(Mkv(indexed).live(blocks = 5), knowsLength = false)
        reader.prepare()
        reader.readAll()
        assertEquals(1, reader.requests)
        assertEquals(false, reader.seekMap!!.isSeekable)
        assertEquals(600, reader.samples.count { it.isVideo })
    }

    @Test
    fun anUnknownLengthOnlyAllowsWhatExoPlayerDoes() {
        // The server may send the whole file for each request, so it is not worth looking around.
        val reader = Reader(indexed, knowsLength = false)
        reader.prepare()
        assertTrue(reader.seekMap!!.isSeekable)
        reader.assertSeeks(33_000_000)

        val other = Reader(Mkv(indexed).withIndexNamedAtTheEnd(), knowsLength = false)
        other.prepare()
        other.readAll()
        assertEquals(600, other.samples.count { it.isVideo })
        assertTrue(other.furthestRequest < indexed.size / 10, "asked for byte ${other.furthestRequest}")
    }

    @Test
    fun aRecordingThatStoppedAtOnceStillOpens() {
        val file = Mkv(indexed).live(blocks = 5)
        val reader = Reader(file.copyOf(Mkv(file).clusters().first().first + 15)) // Only the start of a cluster.
        while (reader.readOnce()) Unit
        assertTrue(reader.seekMap != null)
    }

    @Test
    fun seeksInClustersOfUnknownSize() {
        for (blocks in listOf(3, 4, 7, 8, 40)) {
            val reader = Reader(Mkv(indexed).live(blocks))
            reader.prepare()
            assertTrue(abs(60_000_000 - reader.seekMap!!.durationUs) < 300_000, "$blocks blocks: ${reader.seekMap!!.durationUs}")
            for (second in listOf(30, 1, 59, 14, 45, 0, 29)) reader.assertSeeks(second * 1_000_000L + 300_000)
        }
    }

    @Test
    fun aCutOffTableOfContentsIsNoProblem() {
        val file = Mkv(indexed).withIndexNamedAtTheEnd()
        for (missing in listOf(1, 5, 10, 20)) {
            val reader = Reader(file.copyOf(file.size - missing))
            reader.prepare()
            assertTrue(reader.seekMap!!.isSeekable, "$missing bytes missing")
            for (second in listOf(30, 1, 45, 0, 29)) reader.assertSeeks(second * 1_000_000L + 300_000)
        }
    }

    @Test
    fun findsTheLengthOfARecordingWithBigClusters() {
        val file = Mkv(indexed).withoutIndex(withLength = false, lastClusterPadding = 20_000_000)
        val reader = Reader(file)
        reader.prepare()
        assertTrue(abs(60_000_000 - reader.seekMap!!.durationUs) < 300_000, "length ${reader.seekMap!!.durationUs}")
        assertTrue(reader.bytesRead < file.size + 1_000_000, "read ${reader.bytesRead}") // Nothing twice.
    }

    @Test
    fun onlyTheFirstVideoCounts() {
        // Here the sound claims to be a video, too. It could start anywhere, but the picture cannot.
        for (file in listOf(Mkv(indexed).live(blocks = 5), Mkv(indexed).withoutIndex())) {
            val reader = Reader(Mkv(file).withTwoVideos())
            reader.prepare()
            for (second in listOf(30, 1, 59, 14, 45, 0, 29)) reader.assertSeeks(second * 1_000_000L + 300_000)
        }
    }

    @Test
    fun findsTheTracksAtTheEnd() {
        // Some editors move the description of the tracks to the end of the file when it grows.
        for (blocks in listOf(5, 200)) {
            val reader = Reader(Mkv(indexed).withTracksAtTheEnd(blocks))
            reader.prepare()
            assertTrue(reader.seekMap!!.isSeekable)
            for (second in listOf(30, 1, 59, 14, 45, 0, 29)) reader.assertSeeks(second * 1_000_000L + 300_000)
        }
    }

    @Test
    fun onlyJumpsWhenTheServerCanSendAPart() {
        val file = Mkv(indexed).withIndexNamedAtTheEnd()
        // Such a server sends the whole film again for every jump.
        for (headers in listOf(mapOf("Content-Length" to listOf("${file.size}")), mapOf("Accept-Ranges" to listOf("none")))) {
            val reader = Reader(file, headers = headers)
            reader.readAll()
            assertEquals(0, reader.furthestRequest, "$headers")
            assertTrue(reader.bytesRead < file.size + 70_000, "read ${reader.bytesRead} of ${file.size}")
            assertEquals(600, reader.samples.count { it.isVideo })
            assertEquals(false, reader.seekMap!!.isSeekable)
        }
        val reader = Reader(file, headers = mapOf("accept-ranges" to listOf("bytes")))
        reader.prepare()
        assertTrue(reader.seekMap!!.isSeekable)
        reader.assertSeeks(30_000_000)
    }

    /** Whatever is wrong with a file: if ExoPlayer alone can play it, it must still play. */
    @Test
    fun damagedFilesPlayAsWellAsWithoutThisClass() {
        val random = Random(1)
        val files = listOf(indexed, Mkv(indexed).withIndexNamedAtTheEnd(), Mkv(indexed).withoutIndex(), Mkv(indexed).live(blocks = 9))
        val headers = files.map { Mkv(it).clusters().first().first }
        var played = 0
        val worse = mutableListOf<String>()
        repeat(100) { round ->
            val index = round % files.size
            val file = files[index].copyOf(files[index].size - if (round % 3 == 0) random.nextInt(files[index].size / 2) else 0)
            repeat(1 + random.nextInt(4)) {
                val at = when (random.nextInt(3)) {
                    0 -> random.nextInt(50, headers[index]) // The first bytes only say that this is an MKV file.
                    1 -> file.size - 1 - random.nextInt(600)
                    else -> random.nextInt(file.size)
                }
                file[at] = random.nextInt(256).toByte()
            }
            val plain = Reader(file, isPlain = true).outcome()
            val ours = Reader(file).outcome()
            if (plain != null) {
                played++
                if (plain != ours) worse += "$round: ${ours?.size} instead of ${plain.size} samples"
            }
        }
        assertEquals(emptyList(), worse)
        assertTrue(played > 25, "only $played files were playable")
    }

    @Test
    fun allSamplesArriveWithoutASeek() {
        val expected = Reader(indexed).apply { prepare(); readAll() }.samples
        val actual = Reader(Mkv(indexed).withoutIndex()).apply { prepare(); readAll() }.samples
        assertEquals(600, expected.count { it.isVideo })
        assertEquals(expected, actual)
    }

    @Test
    fun aSeekDuringTheSearchForTheIndexKeepsIt() {
        val reader = Reader(Mkv(indexed).withIndexNamedAtTheEnd())
        while (reader.requests < 3) reader.readOnce()
        assertEquals(null, reader.seekMap)
        reader.extractor.seek(0, 0)
        reader.position = 0
        reader.reopen()
        reader.prepare()
        assertTrue(reader.seekMap!!.isSeekable)
        reader.assertSeeks(20_000_000)
    }

    @Test
    fun thePlayerSeeksInAFileWithoutAnIndex() = runOnPlayerThread {
        val file = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "recording.mkv")
        file.writeBytes(Mkv(indexed).withoutIndex())
        val player = KinelarkPlayer()
        player.setSource(VideoSource(file.path))
        withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ready } }
        assertTrue(player.state.value.isSeekable)
        player.seekTo(57_000)
        player.play()
        withTimeout(15_000) { player.state.first { it.isPlaying } }
        assertTrue(player.currentPositionMs in 57_000..58_500, "at ${player.currentPositionMs}")
        withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended } }
        player.release()
        file.delete()
    }

    @Test
    fun thePlayerSeeksInAFilmFromAServer() = runOnPlayerThread {
        val file = Mkv(indexed).withIndexNamedAtTheEnd()
        for (hasRanges in listOf(true, false)) {
            val server = SocketServer { head ->
                val from = Regex("""(?i)range: bytes=(\d+)-""").find(head)?.groupValues?.get(1)?.toInt()?.takeIf { hasRanges }
                val body = file.copyOfRange(from ?: 0, file.size)
                val ranges = if (hasRanges) "accept-ranges: bytes\r\n" else ""
                val range = if (from != null) "Content-Range: bytes $from-${file.size - 1}/${file.size}\r\n" else ""
                "HTTP/1.1 ${if (from != null) 206 else 200} OK\r\nContent-Length: ${body.size}\r\n$ranges${range}Connection: close\r\n\r\n".encodeToByteArray() + body
            }
            val player = KinelarkPlayer()
            player.setSource(VideoSource("http://127.0.0.1:${server.port}/film.mkv"))
            player.play()
            withTimeout(15_000) { player.state.first { it.isPlaying } }
            assertEquals(hasRanges, player.state.value.isSeekable)
            if (hasRanges) {
                player.seekTo(57_000)
                withTimeout(15_000) { player.state.first { it.status == PlaybackStatus.Ended } }
                assertTrue(player.currentPositionMs >= 59_000, "at ${player.currentPositionMs}")
            }
            assertEquals(null, player.state.value.error)
            player.release()
            server.close()
        }
    }

    private fun seeksEverywhere(file: ByteArray) {
        val reader = Reader(file)
        reader.prepare()
        assertTrue(reader.seekMap!!.isSeekable)
        assertTrue(abs(60_000_000 - reader.seekMap!!.durationUs) < 300_000)
        for (second in listOf(30, 1, 59, 14, 45, 0, 29)) reader.assertSeeks(second * 1_000_000L + 300_000)
    }

    private data class Sample(val isVideo: Boolean, val timeUs: Long, val isKeyFrame: Boolean, val size: Int)

    /** Does what the loader of ExoPlayer does, and counts it. */
    private class Reader(
        private val file: ByteArray,
        private var failAt: Int = -1,
        private var failAtByte: Int = -1,
        private val knowsLength: Boolean = true,
        headers: Map<String, List<String>> = emptyMap(),
        isPlain: Boolean = false,
    ) : ExtractorOutput {

        val samples = mutableListOf<Sample>()
        var seekMap: SeekMap? = null
        var position = 0L
        var requests = 0
        var bytesRead = 0L
        var furthestRequest = 0L
        private var hasTracks = false
        private val buffer = ByteArray(64 * 1024)
        private lateinit var input: DefaultExtractorInput

        val extractor = if (isPlain) {
            DefaultExtractorsFactory().createExtractors().first { it is MatroskaExtractor }
        } else {
            MkvAwareExtractors.createExtractors(Uri.parse("file:///a.mkv"), headers).first { it is MkvExtractor }
        }

        init {
            reopen()
            try {
                extractor.sniff(input)
            } catch (_: EOFException) {
                // ExoPlayer ignores it, too.
            }
            input.resetPeekPosition()
            extractor.init(this)
        }

        fun reopen() {
            requests++
            furthestRequest = maxOf(furthestRequest, position)
            val fails = requests == failAt
            var at = position.toInt()
            val source = DataReader { buffer, offset, length ->
                if (fails || at == failAtByte) {
                    failAt = -1
                    failAtByte = -1
                    throw IOException("connection lost")
                }
                val count = minOf(length, (if (at < failAtByte) failAtByte else file.size) - at)
                if (count <= 0) return@DataReader C.RESULT_END_OF_INPUT
                file.copyInto(buffer, offset, at, at + count)
                at += count
                bytesRead += count
                count
            }
            input = DefaultExtractorInput(source, position, if (knowsLength) file.size.toLong() else C.LENGTH_UNSET.toLong())
        }

        fun readOnce(): Boolean {
            val holder = PositionHolder()
            val result = try {
                extractor.read(input, holder)
            } catch (e: IOException) {
                if (e.message != "connection lost") throw e
                position = input.position
                reopen()
                return true
            }
            if (result == Extractor.RESULT_SEEK) {
                position = holder.position
                reopen()
            }
            return result != Extractor.RESULT_END_OF_INPUT
        }

        fun prepare() {
            while (seekMap == null || !hasTracks) assertTrue(readOnce(), "the file ended before its header")
        }

        fun readAll() {
            while (readOnce()) Unit
        }

        /** Everything in the file, or null if it cannot be played to its end. */
        fun outcome(): List<Sample>? {
            var reads = 0
            try {
                while (readOnce()) check(reads++ < 20_000) { "never ends" }
            } catch (_: IOException) {
                return null
            } catch (e: RuntimeException) {
                // Some nonsense is too much for ExoPlayer, but never for this class.
                if (e.stackTrace.first { "java." !in it.className && "Input" !in it.className }.className.contains("MkvExtractor")) throw e
                return null
            }
            return samples.takeIf { seekMap != null && hasTracks }
        }

        fun assertSeeks(timeUs: Long) {
            position = seekMap!!.getSeekPoints(timeUs).first.position
            extractor.seek(position, timeUs)
            reopen()
            samples.clear()
            while (samples.none { it.isVideo && it.timeUs > timeUs + 2_100_000 } && readOnce()) Unit
            val keys = samples.filter { it.isVideo && it.isKeyFrame }.map { it.timeUs }
            assertEquals(timeUs / 2_000_000 * 2_000_000, keys.first(), "first key frame for $timeUs in $keys")
        }

        private var videoId: Int? = null

        override fun track(id: Int, type: Int): TrackOutput {
            if (type == C.TRACK_TYPE_VIDEO && videoId == null) videoId = id
            return Track(id == videoId)
        }

        override fun endTracks() {
            hasTracks = true
        }

        override fun seekMap(seekMap: SeekMap) {
            this.seekMap = seekMap
        }

        private inner class Track(private val isVideo: Boolean) : TrackOutput {
            override fun format(format: Format) = Unit
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, part: Int): Int {
                val count = input.read(buffer, 0, minOf(length, buffer.size))
                if (count == C.RESULT_END_OF_INPUT && !allowEndOfInput) throw EOFException()
                return count
            }
            override fun sampleData(data: ParsableByteArray, length: Int, part: Int) = data.skipBytes(length)
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, crypto: TrackOutput.CryptoData?) {
                samples += Sample(isVideo, timeUs, flags and C.BUFFER_FLAG_KEY_FRAME != 0, size)
            }
        }
    }

    /** Takes an MKV file apart and puts it together in another way. */
    private class Mkv(private val file: ByteArray) {

        private val unknownSize = bytes(0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF)

        private class Element(val id: Long, val start: Int, val content: Int, val last: Int)

        private val segment = elements(0).first { it.id == 0x18538067L }
        private val parts = elements(segment.content)

        fun clusters() = parts.filter { it.id == CLUSTER }.map { it.start..it.last }

        /** The first table of contents only names a second one, and that one names the index. */
        fun withIndexNamedAtTheEnd(): ByteArray {
            val media = parts.filter { it.id != SEEK_HEAD && it.id != CUES && it.id != VOID }
            val old = parts.first { it.id == SEEK_HEAD }.start - segment.content
            val firstCluster = parts.first { it.id == CLUSTER }.start - segment.content
            check(old == 0)
            val headSize = seekHead(CUES, 0).size
            val body = media.map(::bytes)
            // The clusters must keep their place, because the index counts from the start of the segment.
            val header = media.takeWhile { it.id != CLUSTER }.sumOf { it.last - it.start + 1 }
            val void = void(firstCluster - headSize - header)
            val size = headSize + void.size + body.sumOf { it.size }
            val cues = bytes(parts.first { it.id == CUES })
            return start() + seekHead(SEEK_HEAD, size + cues.size) + void + body.join() + cues + seekHead(CUES, size)
        }

        /** Like a recording: only the media, and no end of the segment. [padding] makes the file bigger. */
        fun withoutIndex(withLength: Boolean = true, padding: Int = 0, lastClusterPadding: Int = 0): ByteArray = start() + parts
            .filter { it.id == INFO || it.id == TRACKS || it.id == CLUSTER }
            .let { all ->
                all.map {
                    when {
                        it.id == INFO && !withLength -> withoutLength(bytes(it))
                        it === all.last() && lastClusterPadding > 0 ->
                            number(CLUSTER, 4) + unknownSize + file.copyOfRange(it.content, it.last + 1) + void(lastClusterPadding)
                        else -> bytes(it)
                    }
                }
            }
            .flatMap { if (padding > 0) listOf(it, void(padding)) else listOf(it) }
            .join()

        /** Like a stream from a camera: small clusters of unknown size, and not even a length. */
        fun live(blocks: Int): ByteArray =
            start() + withoutLength(bytes(parts.first { it.id == INFO })) + bytes(parts.first { it.id == TRACKS }) + smallClusters(blocks)

        /** Only the table of contents at the start knows where the description of the tracks is. */
        fun withTracksAtTheEnd(blocks: Int): ByteArray {
            val info = bytes(parts.first { it.id == INFO })
            val clusters = smallClusters(blocks)
            val position = seekHead(TRACKS, 0).size + info.size + clusters.size
            return start() + seekHead(TRACKS, position) + info + clusters + bytes(parts.first { it.id == TRACKS })
        }

        fun withTwoVideos(): ByteArray {
            val tracks = parts.first { it.id == TRACKS }
            val at = (tracks.content..tracks.last - 2).last {
                file[it] == 0x83.toByte() && file[it + 1] == 0x81.toByte() && file[it + 2] == 2.toByte()
            }
            return file.copyOf().also { it[at + 2] = 1 }
        }

        private fun smallClusters(blocks: Int) = parts.filter { it.id == CLUSTER }.flatMap { cluster ->
            val children = elements(cluster.content, cluster.last + 1)
            val time = bytes(children.first { it.id == TIMESTAMP })
            children.filter { it.id == SIMPLE_BLOCK || it.id == BLOCK_GROUP }.chunked(blocks) {
                number(CLUSTER, 4) + unknownSize + time + it.map(::bytes).join()
            }
        }.join()

        /** The start of the file and a segment of unknown size. */
        private fun start() = file.copyOf(segment.start) + bytes(0x18, 0x53, 0x80, 0x67) + unknownSize

        private fun withoutLength(info: ByteArray): ByteArray {
            val at = (0..info.size - 3).first { info[it] == 0x44.toByte() && info[it + 1] == 0x89.toByte() && info[it + 2] == 0x88.toByte() }
            // A void element of the same size takes its place.
            return info.copyOf().also { bytes(0xEC, 0x40, 0x08).copyInto(it, at) }
        }

        private fun seekHead(id: Long, position: Int): ByteArray {
            val entry = bytes(0x53, 0xAB, 0x84) + number(id, 4) + bytes(0x53, 0xAC, 0x84) + number(position.toLong(), 4)
            return number(SEEK_HEAD, 4) + bytes(0x80 or entry.size + 3) + bytes(0x4D, 0xBB, 0x80 or entry.size) + entry
        }

        /** Empty space of [size] bytes. Its header takes nine of them. */
        private fun void(size: Int) = ByteArray(size).also { (bytes(0xEC, 0x01) + number(size - 9L, 7)).copyInto(it) }

        private fun bytes(element: Element) = file.copyOfRange(element.start, element.last + 1)

        private fun elements(from: Int, until: Int = file.size): List<Element> = buildList {
            var at = from
            while (at < until) {
                val idSize = Integer.numberOfLeadingZeros(file[at].toInt() and 0xFF) - 23
                val id = read(at, idSize)
                val sizeSize = Integer.numberOfLeadingZeros(file[at + idSize].toInt() and 0xFF) - 23
                val content = at + idSize + sizeSize
                val size = read(at + idSize, sizeSize) and ((1L shl 7 * sizeSize) - 1)
                val end = if (id == CLUSTER && size == (1L shl 7 * sizeSize) - 1) {
                    nextCluster(content)
                } else {
                    minOf(content + size, file.size.toLong()).toInt()
                }
                add(Element(id, at, content, end - 1))
                at = end
            }
        }

        private fun nextCluster(from: Int): Int =
            (from until file.size - 4).firstOrNull { file[it] == 0x1F.toByte() && read(it, 4) == CLUSTER } ?: file.size

        private fun read(at: Int, size: Int) = (at until at + size).fold(0L) { value, index -> (value shl 8) or (file[index].toLong() and 0xFF) }

        private fun number(value: Long, size: Int) = ByteArray(size) { (value shr 8 * (size - 1 - it)).toByte() }

        private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

        private fun List<ByteArray>.join() = ByteArray(sumOf { it.size }).also { all ->
            fold(0) { at, part -> part.copyInto(all, at); at + part.size }
        }

        private companion object {
            const val SEEK_HEAD = 0x114D9B74L
            const val INFO = 0x1549A966L
            const val TRACKS = 0x1654AE6BL
            const val CLUSTER = 0x1F43B675L
            const val CUES = 0x1C53BB6BL
            const val VOID = 0xECL
            const val TIMESTAMP = 0xE7L
            const val SIMPLE_BLOCK = 0xA3L
            const val BLOCK_GROUP = 0xA0L
        }
    }
}
