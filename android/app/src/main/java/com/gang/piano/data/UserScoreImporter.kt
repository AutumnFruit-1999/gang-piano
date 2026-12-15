package com.gang.piano.data

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Difficulty
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.midi.MidiParser
import com.gang.piano.domain.midi.MidiToMusicXml
import com.gang.piano.domain.musicxml.MusicXmlParser
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

data class ImportedScore(
    val meta: ScoreMeta,
    val xml: String,
    val timeline: ScoreTimeline,
)

data class UserScoreImportResult(
    val score: ImportedScore?,
    val reason: AppError?,
    /**
     * MIDI 转谱时因为同谱表内重叠而没能进谱面的音符数。
     *
     * 导入照样算成功，但这个数必须让用户看见——静默少几个音，
     * 用户只会觉得谱子本身不对。
     */
    val droppedNotes: Int = 0,
) {
    val ok: Boolean get() = score != null
}

/** 用户曲谱导入：格式分类与元数据提取，不涉及文件系统。 */
object UserScoreImporter {
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_MIDI_BYTES = 2 * 1024 * 1024
    private val parser = MusicXmlParser()

    fun inspect(
        fileName: String,
        bytes: ByteArray,
    ): UserScoreImportResult {
        if (bytes.isEmpty()) {
            return failed(ParseReason.Import.EmptyFile)
        }
        if (bytes.size > MAX_BYTES) {
            return failed(ParseReason.Import.FileTooLarge(bytes.size.toLong(), MAX_BYTES.toLong()))
        }

        val lower = fileName.lowercase()
        if (lower.endsWith(".mid") || lower.endsWith(".midi")) {
            return importMidi(fileName, bytes)
        }
        if (!lower.endsWith(".musicxml") && !lower.endsWith(".xml")) {
            return failed(ParseReason.Import.UnsupportedExtension(lower.substringAfterLast('.', lower)))
        }

        return finish(fileName, String(bytes, Charsets.UTF_8), midiConverted = false, droppedNotes = 0)
    }

    /** MIDI 先转成 MusicXML（单声部双谱表），后面走和 MusicXML 完全一样的流程。 */
    private fun importMidi(
        fileName: String,
        bytes: ByteArray,
    ): UserScoreImportResult {
        if (bytes.size > MAX_MIDI_BYTES) {
            return failed(ParseReason.Import.FileTooLarge(bytes.size.toLong(), MAX_MIDI_BYTES.toLong()))
        }
        val song =
            when (val parsed = MidiParser.parse(bytes)) {
                is Outcome.Success -> parsed.value
                is Outcome.Failure -> return UserScoreImportResult(null, parsed.error)
            }
        val title =
            song.trackName?.takeIf { it.isNotBlank() }
                ?: fileName.substringBeforeLast('.')
        val converted =
            when (val result = MidiToMusicXml.convert(song, title)) {
                is Outcome.Success -> result.value
                is Outcome.Failure -> return UserScoreImportResult(null, result.error)
            }
        return finish(fileName, converted.xml, midiConverted = true, droppedNotes = converted.droppedNotes)
    }

    private fun finish(
        fileName: String,
        xml: String,
        midiConverted: Boolean,
        droppedNotes: Int,
    ): UserScoreImportResult {
        val timeline =
            when (val parsed = parser.parseString(xml)) {
                is Outcome.Success -> parsed.value
                is Outcome.Failure -> return UserScoreImportResult(null, parsed.error)
            }

        val fallbackTitle = fileName.substringBeforeLast('.')
        val rawTitle =
            extractText(xml, "work-title")
                ?: extractText(xml, "movement-title")
                ?: fallbackTitle
        val rawComposer = if (midiConverted) "未知作曲家（MIDI 导入）" else (extractComposer(xml) ?: "未知作曲家")
        val id = "user-${System.currentTimeMillis()}-${(0..999).random()}"

        val meta =
            ScoreMeta(
                id = id,
                title = rawTitle.ifBlank { fallbackTitle },
                composer = rawComposer,
                arranger = null,
                difficulty = Difficulty.CUSTOM,
                keySignature = "",
                timeSignature = "",
                bpm = timeline.bpm.roundToInt().coerceAtLeast(1),
                durationSec = (timeline.durationMs / 1000.0).roundToInt(),
                pitchLow = timeline.lowestMidi,
                pitchHigh = timeline.highestMidi,
                tags = if (midiConverted) listOf("我的导入", "MIDI 转换") else listOf("我的导入"),
                coverPath = null,
                scorePath = "user-scores/$id.musicxml",
                midiPath = null,
                audio = AudioSet(null, null, null, "off", 0, timeline.bpm.roundToInt()),
                hasFingering = timeline.hasFingering,
                hasPedal = timeline.hasPedal,
                copyright = "用户导入，版权自负",
            )
        return UserScoreImportResult(ImportedScore(meta, xml, timeline), null, droppedNotes)
    }

    private fun failed(reason: ParseReason): UserScoreImportResult = UserScoreImportResult(null, AppError.Parse(reason))

    private fun extractText(
        xml: String,
        tag: String,
    ): String? =
        try {
            val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xml)))
            val nodes = doc.getElementsByTagName(tag)
            if (nodes.length > 0) {
                nodes
                    .item(0)
                    .textContent
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        } catch (e: Exception) {
            timber.log.Timber.d(e, "extractText($tag) 解析失败，使用默认值")
            null // 提取失败不阻止导入，标题/作曲者使用默认值
        }

    private fun extractComposer(xml: String): String? =
        try {
            val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xml)))
            val creators = doc.getElementsByTagName("creator")
            var found: String? = null
            for (i in 0 until creators.length) {
                val el = creators.item(i) as? Element ?: continue
                if (el.getAttribute("type") == "composer") {
                    val text = el.textContent?.trim()
                    if (!text.isNullOrEmpty()) {
                        found = text
                        break
                    }
                }
            }
            found
        } catch (e: Exception) {
            timber.log.Timber.d(e, "extractComposer 解析失败，使用默认值")
            null // 提取失败不阻止导入
        }
}
