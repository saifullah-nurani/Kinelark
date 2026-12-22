package io.github.saifullah.nurani.kinelark.internal

/** Text shown from [startMs] (inclusive) to [endMs] (exclusive). */
internal data class TimedCue(val startMs: Long, val endMs: Long, val text: String)

/** Reads WebVTT and SRT. Styling and positions are dropped; only the text and times are kept. */
internal object SubtitleParser {

    private val timing = Regex(
        """^\s*(?:(\d+):)?(\d{1,2}):(\d{1,2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{1,2})[.,](\d{1,3})(?:\s.*)?$""",
    )
    private val tag = Regex("""</?[a-zA-Z][^<>]*>|<[\d:.]+>|\{\\[^}]*\}""")

    /** @throws IllegalArgumentException if the file holds no subtitles. */
    fun parse(bytes: ByteArray): List<TimedCue> = parse(decode(bytes))

    fun parse(content: String): List<TimedCue> {
        val lines = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val cues = mutableListOf<TimedCue>()
        var i = 0
        while (i < lines.size) {
            val match = timing.matchEntire(lines[i])
            i++
            if (match == null) continue
            val start = match.toMs(1)
            val end = match.toMs(5)
            val text = StringBuilder()
            while (i < lines.size && lines[i].isNotBlank()) {
                // Some SRT files have no blank line between cues.
                val nextIsTiming = i + 1 < lines.size && timing.matches(lines[i + 1])
                if (timing.matches(lines[i]) || (nextIsTiming && lines[i].trim().all(Char::isDigit))) break
                if (text.isNotEmpty()) text.append('\n')
                text.append(lines[i].trim())
                i++
            }
            val clean = clean(text.toString())
            if (end > start && clean.isNotBlank()) cues += TimedCue(start, end, clean)
        }
        require(cues.isNotEmpty()) { "No WebVTT or SRT cues found" }
        return cues.sortedBy { it.startMs }
    }

    fun decode(bytes: ByteArray): String = when {
        bytes.startsWith(0xFF, 0xFE) -> bytes.decodeUtf16(littleEndian = true)
        bytes.startsWith(0xFE, 0xFF) -> bytes.decodeUtf16(littleEndian = false)
        else -> try {
            bytes.decodeToString(throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            // Older SRT files are often Latin-1, where each byte is one character.
            CharArray(bytes.size) { (bytes[it].toInt() and 0xFF).toChar() }.concatToString()
        }
    }

    private fun clean(text: String): String = text
        .replace(tag, "")
        .replace("&nbsp;", "\u00A0")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&lrm;", "\u200E")
        .replace("&rlm;", "\u200F")
        .replace("&amp;", "&")
        .trim()

    private fun MatchResult.toMs(firstGroup: Int): Long {
        val hours = groupValues[firstGroup].toLongOrNull() ?: 0L
        val minutes = groupValues[firstGroup + 1].toLong()
        val seconds = groupValues[firstGroup + 2].toLong()
        val millis = groupValues[firstGroup + 3].padEnd(3, '0').toLong()
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }

    private fun ByteArray.startsWith(first: Int, second: Int): Boolean =
        size >= 2 && this[0] == first.toByte() && this[1] == second.toByte()

    private fun ByteArray.decodeUtf16(littleEndian: Boolean): String {
        val chars = CharArray((size - 2) / 2) { index ->
            val a = this[2 + index * 2].toInt() and 0xFF
            val b = this[3 + index * 2].toInt() and 0xFF
            (if (littleEndian) (b shl 8) or a else (a shl 8) or b).toChar()
        }
        return chars.concatToString()
    }
}

/** The lines to show at [positionMs]. */
internal fun List<TimedCue>.linesAt(positionMs: Long): List<String> =
    filter { positionMs >= it.startMs && positionMs < it.endMs }.map { it.text }
