package io.github.saifullah.nurani.kinelark.internal

import kotlin.random.Random

// The random order of a playlist, as a list of its indices. Kept apart so it can be tested on its own.

/** Every index once, with [first] at the start when it is one of them. */
internal fun shuffledOrder(size: Int, first: Int, random: Random = Random): List<Int> {
    val others = (0 until size).filter { it != first }.shuffled(random)
    return if (first in 0 until size) listOf(first) + others else others
}

/** A new round. It does not start with [last], so nothing plays twice in a row. */
internal fun nextRound(size: Int, last: Int, random: Random = Random): List<Int> {
    val order = (0 until size).shuffled(random)
    return if (size > 1 && order.first() == last) order.drop(1) + last else order
}

/** The user chose [index]. It plays right after [current], and what has not played yet still follows. */
internal fun List<Int>.withChosen(index: Int, current: Int): List<Int> {
    if (index == current) return this
    val others = this - index
    val at = others.indexOf(current) + 1
    return others.take(at) + index + others.drop(at)
}

/** An item came in at [index]. It gets a random place after [current]. */
internal fun List<Int>.withAdded(index: Int, current: Int, random: Random = Random): List<Int> {
    val place = indexOf(current) + 1
    val moved = map { if (it >= index) it + 1 else it }
    val at = random.nextInt(place, size + 1)
    return moved.take(at) + index + moved.drop(at)
}

internal fun List<Int>.withRemoved(index: Int): List<Int> = (this - index).map { if (it > index) it - 1 else it }

internal fun List<Int>.withMoved(from: Int, to: Int): List<Int> = map { movedIndex(it, from, to) }

/** Where the item at [index] is after another one, or the item itself, moved. */
internal fun movedIndex(index: Int, from: Int, to: Int): Int = when (index) {
    from -> to
    in (from + 1)..to -> index - 1
    in to until from -> index + 1
    else -> index
}
