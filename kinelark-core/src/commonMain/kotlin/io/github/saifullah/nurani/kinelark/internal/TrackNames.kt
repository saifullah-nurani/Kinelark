package io.github.saifullah.nurani.kinelark.internal

/**
 * One name for each track, so that a viewer can choose between them.
 *
 * Films from the internet often give all their languages the same title, for example the name of a website. A title that
 * several tracks share says nothing about them, so then the next name counts, and in the end a number.
 *
 * @param names What each track can be called, the best name first. No list is empty.
 */
internal fun distinctNames(names: List<List<String>>): List<String> {
    val choice = IntArray(names.size)
    while (true) {
        val chosen = names.mapIndexed { index, all -> all[choice[index]] }
        val shared = chosen.indices.filter { index -> chosen.count { it == chosen[index] } > 1 }
        val next = shared.filter { choice[it] < names[it].lastIndex }
        if (next.isEmpty()) {
            return chosen.mapIndexed { index, name ->
                val number = chosen.take(index).count { it == name } + 1
                if (number == 1) name else "$name ($number)"
            }
        }
        next.forEach { choice[it]++ }
    }
}
