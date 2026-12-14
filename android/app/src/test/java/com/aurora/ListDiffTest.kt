package com.aurora

import org.junit.Assert.assertEquals
import org.junit.Test

class ListDiffTest {
    @Test fun findsWhatWasAddedAndWhatWasRemovedWithItsOldPlace() {
        val c = ListDiff.compare(listOf("a", "b", "c"), listOf("a", "c", "d"))
        assertEquals(setOf("d"), c.added)
        assertEquals(listOf(1 to "b"), c.removed)
    }

    @Test fun noChangeIsEmpty() {
        val c = ListDiff.compare(listOf("a"), listOf("a"))
        assertEquals(emptySet<String>(), c.added)
        assertEquals(emptyList<Pair<Int, String>>(), c.removed)
    }
}
