package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.nextRound
import io.github.saifullah.nurani.kinelark.internal.shuffledOrder
import io.github.saifullah.nurani.kinelark.internal.withAdded
import io.github.saifullah.nurani.kinelark.internal.withChosen
import io.github.saifullah.nurani.kinelark.internal.withMoved
import io.github.saifullah.nurani.kinelark.internal.withRemoved
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class PlayOrderTest {

    @Test
    fun everyItemPlaysOnceAndTheCurrentOneComesFirst() {
        repeat(50) { seed ->
            val order = shuffledOrder(size = 8, first = 5, Random(seed))
            assertEquals(5, order.first())
            assertEquals((0..7).toList(), order.sorted())
        }
        assertEquals(emptyList(), shuffledOrder(size = 0, first = -1))
    }

    @Test
    fun aNewRoundNeverRepeatsTheLastItem() {
        repeat(200) { seed ->
            val order = nextRound(size = 3, last = 1, Random(seed))
            assertNotEquals(1, order.first())
            assertEquals(listOf(0, 1, 2), order.sorted())
        }
        assertEquals(listOf(0), nextRound(size = 1, last = 0))
    }

    @Test
    fun aChosenItemPlaysNextAndTheRestStillFollows() {
        val order = listOf(4, 2, 0, 3, 1)
        assertEquals(listOf(4, 2, 1, 0, 3), order.withChosen(1, current = 2))
        assertEquals(listOf(2, 4, 0, 3, 1), order.withChosen(4, current = 2))
        assertEquals(order, order.withChosen(2, current = 2))
    }

    @Test
    fun editsKeepTheOrderInStep() {
        // Playlist a b c d, playing order d b a c, and b is on.
        val order = listOf(3, 1, 0, 2)
        assertEquals(listOf(2, 1, 0), order.withRemoved(2))
        // d moves to the front: d a b c. The same items play in the same order.
        assertEquals(listOf(0, 2, 1, 3), order.withMoved(from = 3, to = 0))
        assertEquals(order, order.withMoved(from = 3, to = 0).withMoved(from = 0, to = 3))
        repeat(50) { seed ->
            val added = order.withAdded(index = 1, current = 1, Random(seed))
            // b is now at 2. The new item plays some time after it.
            assertEquals(listOf(4, 2), added.take(2))
            assertEquals(listOf(0, 1, 2, 3, 4), added.sorted())
        }
    }
}
