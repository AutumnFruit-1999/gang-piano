package com.gang.piano.domain

import com.gang.piano.domain.musicxml.MusicXmlParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicXmlProductionTest {
    private fun xml() = javaClass.classLoader!!.getResource("polyphonic-ties.musicxml")!!.readText()

    @Test
    fun `parts align at longest voice and ties sustain across tempo changes`() {
        val result = MusicXmlParser().parseString(xml()) as Outcome.Success
        val timeline = result.value
        assertEquals(2, timeline.measures.size)
        assertEquals(2000L, timeline.measures[1].startMs)
        assertEquals(6000L, timeline.durationMs)
        assertEquals(5, timeline.notes.size)
        val tied = timeline.notes.single { it.midi == 60 }
        assertEquals(6000L, tied.durationMs)
        assertEquals(Hand.LEFT, timeline.notes.single { it.midi == 48 }.hand)
        assertEquals(listOf(2000L, 3000L, 4000L, 5000L), timeline.measures[1].beatPositionsMs)
    }

    @Test
    fun `repeat notation is rejected with an actionable error`() {
        val repeated = xml().replace("</measure>", "<barline><repeat direction=\"backward\"/></barline></measure>")
        val result = MusicXmlParser().parseString(repeated)
        assertTrue(result is Outcome.Failure)
        val error = (result as Outcome.Failure).error as AppError.Parse
        assertTrue(error.reason is ParseReason.MusicXml.UnsupportedFeature)
    }
}
