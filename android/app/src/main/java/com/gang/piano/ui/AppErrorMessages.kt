package com.gang.piano.ui

import android.content.Context
import com.gang.piano.R
import com.gang.piano.domain.AppError
import com.gang.piano.domain.ParseReason

/**
 * 把结构化错误翻译成用户看得懂的话。
 *
 * domain 层只说「发生了什么」，文案全部来自 strings.xml。所有 `when` 都不写 `else`：
 * 以后新增错误类型时这里会编译失败，而不是悄悄漏掉一个分支。
 *
 * 注意这里不把 `Throwable.message` 拼给用户——那是内部实现细节，
 * 真要排查看 Timber 日志。
 */
fun AppError.toUserMessage(context: Context): String =
    when (this) {
        is AppError.Network -> context.getString(R.string.error_network)
        is AppError.Server -> context.getString(R.string.error_server, code)
        is AppError.Parse -> reason.toUserMessage(context)
        AppError.CacheMiss -> context.getString(R.string.error_cache_miss)
        is AppError.AudioUnavailable -> context.getString(R.string.error_audio_unavailable)
        AppError.SoundFontUnavailable -> context.getString(R.string.error_soundfont_unavailable)
        AppError.ConfigMissing -> context.getString(R.string.error_config_missing)
        AppError.StorageInsufficient -> context.getString(R.string.error_storage_insufficient)
    }

fun ParseReason.toUserMessage(context: Context): String =
    when (this) {
        is ParseReason.MusicXml -> musicXmlMessage(context)
        is ParseReason.Midi -> midiMessage(context)
        is ParseReason.OutOfRange ->
            context.getString(R.string.parse_out_of_range, field, value, allowed)

        is ParseReason.Import -> importMessage(context)
    }

private fun ParseReason.Import.importMessage(context: Context): String =
    when (this) {
        ParseReason.Import.EmptyFile -> context.getString(R.string.import_empty_file)
        is ParseReason.Import.FileTooLarge ->
            context.getString(R.string.import_file_too_large, formatBytes(limitBytes))

        is ParseReason.Import.UnsupportedExtension ->
            context.getString(R.string.import_unsupported_extension, extension)
    }

private fun formatBytes(bytes: Long): String =
    if (bytes >= BYTES_PER_MB) {
        "${bytes / BYTES_PER_MB}MB"
    } else {
        "${bytes / BYTES_PER_KB}KB"
    }

private const val BYTES_PER_KB = 1024L
private const val BYTES_PER_MB = 1024L * 1024L

private fun ParseReason.MusicXml.musicXmlMessage(context: Context): String =
    when (this) {
        is ParseReason.MusicXml.UnsupportedRoot ->
            context.getString(R.string.parse_unsupported_root, rootTag)

        is ParseReason.MusicXml.UnsupportedFeature -> "暂不支持：$feature"
        ParseReason.MusicXml.NoPart -> context.getString(R.string.parse_no_part)
        ParseReason.MusicXml.NoMeasure -> context.getString(R.string.parse_no_measure)
        ParseReason.MusicXml.NoNote -> context.getString(R.string.parse_no_note)
        is ParseReason.MusicXml.InvalidNote ->
            context.getString(R.string.parse_invalid_note, measureIndex + 1)

        is ParseReason.MusicXml.PitchOutOfRange ->
            context.getString(R.string.parse_pitch_out_of_range, measureIndex + 1, midi)
        ParseReason.MusicXml.EmptyDocument -> context.getString(R.string.parse_empty_document)
        is ParseReason.MusicXml.MalformedXml -> context.getString(R.string.parse_malformed_xml)
        is ParseReason.MusicXml.ParserInitFailed ->
            context.getString(R.string.parse_parser_init_failed)

        is ParseReason.MusicXml.HardeningUnsupported ->
            context.getString(R.string.parse_xml_hardening)
    }

private fun ParseReason.Midi.midiMessage(context: Context): String =
    when (this) {
        ParseReason.Midi.NotMidiFile -> context.getString(R.string.parse_not_midi)
        is ParseReason.Midi.BadHeaderLength ->
            context.getString(R.string.parse_midi_bad_header_length, headerLength)

        ParseReason.Midi.Format2Unsupported -> context.getString(R.string.parse_midi_format2)
        ParseReason.Midi.SmpteUnsupported -> context.getString(R.string.parse_midi_smpte)
        is ParseReason.Midi.BadDivision ->
            context.getString(R.string.parse_midi_bad_division, division)

        ParseReason.Midi.BadTrackLength -> context.getString(R.string.parse_midi_bad_track_length)
        ParseReason.Midi.Truncated -> context.getString(R.string.parse_midi_truncated)
        ParseReason.Midi.MissingStatus -> context.getString(R.string.parse_midi_missing_status)
        ParseReason.Midi.BadVariableLength -> context.getString(R.string.parse_midi_bad_vlq)
        is ParseReason.Midi.UnknownEvent ->
            context.getString(R.string.parse_midi_unknown_event, status)

        is ParseReason.Midi.TooManyNotes ->
            context.getString(R.string.parse_midi_too_many_notes, limit)

        ParseReason.Midi.NoNote -> context.getString(R.string.parse_midi_no_note)
    }
