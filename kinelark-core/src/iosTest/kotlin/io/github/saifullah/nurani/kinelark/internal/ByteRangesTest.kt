package io.github.saifullah.nurani.kinelark.internal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ByteRangesTest {

    @Test
    fun touchingPartsAreJoined() {
        val ranges = ByteRanges()
        ranges.add(0, 10)
        ranges.add(20, 30)
        ranges.add(40, 50)
        assertEquals("0-10,20-30,40-50", ranges.toString())
        ranges.add(10, 20)
        assertEquals("0-30,40-50", ranges.toString())
        ranges.add(25, 60)
        assertEquals("0-60", ranges.toString())
        ranges.add(5, 5)
        ranges.add(9, 3)
        assertEquals(60, ranges.size)
    }

    @Test
    fun lookups() {
        val ranges = ByteRanges.parse("10-20,30-40")
        assertNull(ranges.endAt(9))
        assertEquals(20, ranges.endAt(10))
        assertEquals(20, ranges.endAt(19))
        assertNull(ranges.endAt(20))
        assertEquals(10, ranges.nextStart(0))
        assertEquals(30, ranges.nextStart(10))
        assertNull(ranges.nextStart(30))
    }

    @Test
    fun damagedTextIsIgnored() {
        assertEquals("", ByteRanges.parse("").toString())
        assertEquals("5-6", ByteRanges.parse("a-b,5-6,7").toString())
    }
}
