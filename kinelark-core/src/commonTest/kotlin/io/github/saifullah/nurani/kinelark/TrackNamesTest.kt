package io.github.saifullah.nurani.kinelark

import io.github.saifullah.nurani.kinelark.internal.distinctNames
import kotlin.test.Test
import kotlin.test.assertEquals

class TrackNamesTest {

    @Test
    fun aGoodTitleStays() =
        check("English", "Commentary", of = listOf(listOf("English", "English"), listOf("Commentary", "English")))

    @Test
    fun aTitleThatAllTracksShareSaysNothing() =
        check("Hindi", "Telugu", of = listOf(listOf("a.website", "Hindi", "Hindi 5.1"), listOf("a.website", "Telugu", "Telugu 5.1")))

    @Test
    fun onlyTheTracksWithTheSharedTitleChange() =
        check("Hindi", "Telugu", "Director", of = listOf(listOf("a", "Hindi"), listOf("a", "Telugu"), listOf("Director", "Hindi")))

    @Test
    fun theSameLanguageTwice() {
        check("Hindi 5.1", "Hindi Stereo", of = listOf(listOf("Hindi", "Hindi 5.1"), listOf("Hindi", "Hindi Stereo")))
        check("Hindi", "Hindi (2)", "Hindi (3)", of = List(3) { listOf("Hindi") })
    }

    @Test
    fun aNextNameThatIsAlreadyInUse() =
        check("Hindi 5.1", "Telugu", "Hindi Stereo", of = listOf(listOf("a", "Hindi", "Hindi 5.1"), listOf("a", "Telugu"), listOf("Hindi", "Hindi Stereo")))

    @Test
    fun nothingToName() = check(of = emptyList())

    private fun check(vararg expected: String, of: List<List<String>>) = assertEquals(expected.toList(), distinctNames(of))
}
