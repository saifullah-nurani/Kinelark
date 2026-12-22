package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.SubtitleParser
import io.github.saifullah.nurani.kinelark.internal.TimedCue
import io.github.saifullah.nurani.kinelark.internal.linesAt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SubtitleParserTest {

    @Test
    fun webVtt() {
        val cues = SubtitleParser.parse(
            """
            WEBVTT - Title

            STYLE
            ::cue { color: red }

            NOTE a comment
            on two lines

            intro
            00:01.500 --> 00:03.000 align:start position:10%
            <v Anna>Hello <i>there</i>
            second line

            01:00:00.000 --> 01:00:02.000
            <00:00:01.000>Tom &amp; Jerry &lt;3
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                TimedCue(1_500, 3_000, "Hello there\nsecond line"),
                TimedCue(3_600_000, 3_602_000, "Tom & Jerry <3"),
            ),
            cues,
        )
    }

    @Test
    fun srtWithWindowsLinesAndBom() {
        val cues = SubtitleParser.parse("\uFEFF1\r\n00:00:01,000 --> 00:00:02,000\r\n{\\an8}<font color=\"red\">Hi</font>\r\n\r\n2\r\n00:00:02,000 --> 00:00:03,000\r\nBye\r\n")
        assertEquals(listOf(TimedCue(1_000, 2_000, "Hi"), TimedCue(2_000, 3_000, "Bye")), cues)
    }

    @Test
    fun srtWithoutBlankLines() {
        val cues = SubtitleParser.parse("1\n00:00:01,000 --> 00:00:02,000\n42\n2\n00:00:03,000 --> 00:00:04,000\nBye")
        assertEquals(listOf(TimedCue(1_000, 2_000, "42"), TimedCue(3_000, 4_000, "Bye")), cues)
    }

    @Test
    fun comparisonSignsAreNotTags() {
        assertEquals("a < b and c > d", SubtitleParser.parse("00:01.000 --> 00:02.000\na < b and c > d").single().text)
    }

    @Test
    fun cuesAreSortedAndBadOnesDropped() {
        val cues = SubtitleParser.parse(
            "WEBVTT\n\n00:05.000 --> 00:06.000\nlate\n\n00:03.000 --> 00:02.000\nbackwards\n\n00:01.000 --> 00:02.000\nearly\n\n00:07.000 --> 00:08.000\n<i></i>\n",
        )
        assertEquals(listOf("early", "late"), cues.map { it.text })
    }

    @Test
    fun filesWithoutCuesFail() {
        assertFailsWith<IllegalArgumentException> { SubtitleParser.parse("") }
        assertFailsWith<IllegalArgumentException> { SubtitleParser.parse("<html>404</html>") }
        assertFailsWith<IllegalArgumentException> { SubtitleParser.parse("WEBVTT\n\n") }
    }

    @Test
    fun encodings() {
        val latin1 = byteArrayOf('c'.code.toByte(), 'a'.code.toByte(), 'f'.code.toByte(), 0xE9.toByte())
        assertEquals("café", SubtitleParser.decode(latin1))
        assertEquals("नमस्ते", SubtitleParser.decode("नमस्ते".encodeToByteArray()))
        assertEquals("Aé", SubtitleParser.decode(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41, 0x00, 0xE9.toByte(), 0x00)))
        assertEquals("Aé", SubtitleParser.decode(byteArrayOf(0xFE.toByte(), 0xFF.toByte(), 0x00, 0x41, 0x00, 0xE9.toByte())))
    }

    @Test
    fun overlappingCuesShowTogether() {
        val cues = listOf(TimedCue(0, 2_000, "one"), TimedCue(1_000, 3_000, "two"))
        assertEquals(listOf("one"), cues.linesAt(0))
        assertEquals(listOf("one", "two"), cues.linesAt(1_500))
        assertEquals(listOf("two"), cues.linesAt(2_000))
        assertEquals(emptyList(), cues.linesAt(3_000))
    }
}
