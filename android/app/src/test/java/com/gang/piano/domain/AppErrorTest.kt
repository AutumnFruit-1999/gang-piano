package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 错误类型本身没有逻辑，但「每一种都构造得到、字段都读得到」是 UI 穷举 `when` 的前提。
 * 漏掉一个构造器，编译能过，运行时才炸。
 */
class AppErrorTest {
    private val boom = IllegalStateException("boom")

    @Test
    fun `网络与服务器错误带着自己的字段`() {
        assertSame(boom, AppError.Network(boom).cause)

        val server = AppError.Server(503, "upstream down")
        assertEquals(503, server.code)
        assertEquals("upstream down", server.body)
        assertNull(AppError.Server(500, null).body)
    }

    @Test
    fun `其余 AppError 分支都能构造`() {
        val parse = AppError.Parse(ParseReason.Midi.NoNote)
        assertEquals(ParseReason.Midi.NoNote, parse.reason)

        assertSame(boom, AppError.AudioUnavailable(boom).cause)
        assertEquals(AppError.CacheMiss, AppError.CacheMiss)
        assertEquals(AppError.SoundFontUnavailable, AppError.SoundFontUnavailable)
        assertEquals(AppError.ConfigMissing, AppError.ConfigMissing)
        assertEquals(AppError.StorageInsufficient, AppError.StorageInsufficient)
    }

    @Test
    fun `MusicXml 的每一种原因都能构造`() {
        assertEquals("score-timewise", ParseReason.MusicXml.UnsupportedRoot("score-timewise").rootTag)
        assertEquals(ParseReason.MusicXml.NoPart, ParseReason.MusicXml.NoPart)
        assertEquals(ParseReason.MusicXml.NoMeasure, ParseReason.MusicXml.NoMeasure)
        assertEquals(ParseReason.MusicXml.NoNote, ParseReason.MusicXml.NoNote)
        assertEquals(3, ParseReason.MusicXml.InvalidNote(3).measureIndex)

        val pitch = ParseReason.MusicXml.PitchOutOfRange(200, 7)
        assertEquals(200, pitch.midi)
        assertEquals(7, pitch.measureIndex)

        assertEquals(ParseReason.MusicXml.EmptyDocument, ParseReason.MusicXml.EmptyDocument)
        assertSame(boom, ParseReason.MusicXml.MalformedXml(boom).cause)
        assertSame(boom, ParseReason.MusicXml.ParserInitFailed(boom).cause)

        val hardening = ParseReason.MusicXml.HardeningUnsupported("feature-x", boom)
        assertEquals("feature-x", hardening.feature)
        assertSame(boom, hardening.cause)
    }

    @Test
    fun `Midi 的每一种原因都能构造`() {
        assertEquals(ParseReason.Midi.NotMidiFile, ParseReason.Midi.NotMidiFile)
        assertEquals(3, ParseReason.Midi.BadHeaderLength(3).headerLength)
        assertEquals(ParseReason.Midi.Format2Unsupported, ParseReason.Midi.Format2Unsupported)
        assertEquals(ParseReason.Midi.SmpteUnsupported, ParseReason.Midi.SmpteUnsupported)
        assertEquals(0, ParseReason.Midi.BadDivision(0).division)
        assertEquals(ParseReason.Midi.BadTrackLength, ParseReason.Midi.BadTrackLength)
        assertEquals(ParseReason.Midi.Truncated, ParseReason.Midi.Truncated)
        assertEquals(ParseReason.Midi.MissingStatus, ParseReason.Midi.MissingStatus)
        assertEquals(ParseReason.Midi.BadVariableLength, ParseReason.Midi.BadVariableLength)
        assertEquals(0xF5, ParseReason.Midi.UnknownEvent(0xF5).status)
        assertEquals(20_000, ParseReason.Midi.TooManyNotes(20_000).limit)
        assertEquals(ParseReason.Midi.NoNote, ParseReason.Midi.NoNote)
    }

    @Test
    fun `越界与导入原因都能构造`() {
        val outOfRange = ParseReason.OutOfRange("速度", "400", "20 到 300")
        assertEquals("速度", outOfRange.field)
        assertEquals("400", outOfRange.value)
        assertEquals("20 到 300", outOfRange.allowed)

        assertEquals(ParseReason.Import.EmptyFile, ParseReason.Import.EmptyFile)

        val tooLarge = ParseReason.Import.FileTooLarge(5L, 4L)
        assertEquals(5L, tooLarge.bytes)
        assertEquals(4L, tooLarge.limitBytes)

        assertEquals("pdf", ParseReason.Import.UnsupportedExtension("pdf").extension)
    }
}
