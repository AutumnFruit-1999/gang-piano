package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DifficultyTest {
    @Test
    fun `all 5 keys resolve`() {
        assertEquals(Difficulty.BEGINNER, Difficulty.ofKey("beginner"))
        assertEquals(Difficulty.ELEMENTARY, Difficulty.ofKey("elementary"))
        assertEquals(Difficulty.INTERMEDIATE, Difficulty.ofKey("intermediate"))
        assertEquals(Difficulty.ADVANCED, Difficulty.ofKey("advanced"))
        assertEquals(Difficulty.CUSTOM, Difficulty.ofKey("custom"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `unknown key throws`() {
        Difficulty.ofKey("expert")
    }

    @Test
    fun `unknown key returns null with safe variant`() {
        assertNull(Difficulty.ofKeyOrNull("expert"))
    }

    @Test
    fun `ordinal order matches difficulty progression`() {
        val ordered = Difficulty.entries.toList()
        assertEquals(Difficulty.BEGINNER, ordered[0])
        assertEquals(Difficulty.ELEMENTARY, ordered[1])
        assertEquals(Difficulty.INTERMEDIATE, ordered[2])
        assertEquals(Difficulty.ADVANCED, ordered[3])
        assertEquals(Difficulty.CUSTOM, ordered[4])
    }

    @Test
    fun `custom is last in ordinal`() {
        val maxOrdinal = Difficulty.entries.maxOf { it.ordinal }
        assertEquals(Difficulty.CUSTOM.ordinal, maxOrdinal)
    }
}
