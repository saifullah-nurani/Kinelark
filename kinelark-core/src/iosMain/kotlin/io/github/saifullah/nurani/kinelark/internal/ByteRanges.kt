package io.github.saifullah.nurani.kinelark.internal

/** The parts of a file that are already on disk. Ends are exclusive. */
internal class ByteRanges(initial: List<Pair<Long, Long>> = emptyList()) {

    private val parts = mutableListOf<Pair<Long, Long>>()

    init {
        initial.forEach { (start, end) -> add(start, end) }
    }

    val size: Long get() = parts.sumOf { (start, end) -> end - start }

    fun add(start: Long, end: Long) {
        if (end <= start) return
        val (touching, apart) = parts.partition { (from, to) -> from <= end && to >= start }
        parts.clear()
        parts += apart
        parts += minOf(start, touching.minOfOrNull { it.first } ?: start) to maxOf(end, touching.maxOfOrNull { it.second } ?: end)
        parts.sortBy { it.first }
    }

    fun clear() = parts.clear()

    /** Where the stored part that contains [offset] ends, or null when that byte is missing. */
    fun endAt(offset: Long): Long? = parts.firstOrNull { (start, end) -> offset in start until end }?.second

    /** Where the next stored part after [offset] starts. */
    fun nextStart(offset: Long): Long? = parts.firstOrNull { (start, _) -> start > offset }?.first

    override fun toString(): String = parts.joinToString(",") { (start, end) -> "$start-$end" }

    companion object {
        fun parse(text: String): ByteRanges = ByteRanges(
            text.split(',').mapNotNull { part ->
                val start = part.substringBefore('-').toLongOrNull() ?: return@mapNotNull null
                val end = part.substringAfter('-').toLongOrNull() ?: return@mapNotNull null
                start to end
            },
        )
    }
}
