package com.gang.piano.data

import com.gang.piano.domain.MidiException
import com.gang.piano.domain.MidiParser
import com.gang.piano.domain.MidiToMusicXml
import com.gang.piano.domain.MusicXmlException
import com.gang.piano.domain.MusicXmlParser
import com.gang.piano.domain.ScoreTimeline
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
    val reason: String?,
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
            return UserScoreImportResult(null, "文件是空的")
        }
        if (bytes.size > MAX_BYTES) {
            return UserScoreImportResult(null, "谱面超过 4MB，暂不支持")
        }

        val lower = fileName.lowercase()
        if (lower.endsWith(".mid") || lower.endsWith(".midi")) {
            return importMidi(fileName, bytes)
        }
        if (!lower.endsWith(".musicxml") && !lower.endsWith(".xml")) {
            return UserScoreImportResult(null, "格式不支持：请选择 .musicxml、.xml、.mid 或 .midi 文件")
        }

        return finish(fileName, String(bytes, Charsets.UTF_8), midiConverted = false)
    }

    /** MIDI 先转成 MusicXML（单声部双谱表），后面走和 MusicXML 完全一样的流程。 */
    private fun importMidi(
        fileName: String,
        bytes: ByteArray,
    ): UserScoreImportResult {
        if (bytes.size > MAX_MIDI_BYTES) {
            return UserScoreImportResult(null, "MIDI 超过 2MB，暂不支持")
        }
        val song =
            try {
                MidiParser.parse(bytes)
            } catch (e: MidiException) {
                return UserScoreImportResult(null, "MIDI 解析失败：${e.message ?: "文件已损坏"}")
            } catch (e: Exception) {
                return UserScoreImportResult(null, "MIDI 解析失败：${e.message ?: "无法读取"}")
            }
        if (song.notes.isEmpty()) {
            return UserScoreImportResult(null, "MIDI 里没有可演奏的音符，请检查是否选错了文件")
        }
        val title =
            song.trackName?.takeIf { it.isNotBlank() }
                ?: fileName.substringBeforeLast('.')
        val xml =
            try {
                MidiToMusicXml.convert(song, title)
            } catch (e: Exception) {
                return UserScoreImportResult(null, "MIDI 转换失败：${e.message ?: "音符合法性有问题"}")
            }
        return finish(fileName, xml, midiConverted = true)
    }

    private fun finish(
        fileName: String,
        xml: String,
        midiConverted: Boolean,
    ): UserScoreImportResult {
        val timeline =
            try {
                parser.parseString(xml)
            } catch (e: MusicXmlException) {
                return UserScoreImportResult(null, "谱面损坏或缺少必要轨道：${e.message}")
            } catch (e: Exception) {
                return UserScoreImportResult(null, "谱面损坏：无法解析 XML（${e.message ?: "格式错误"}）")
            }
        if (timeline.notes.isEmpty()) {
            return UserScoreImportResult(null, "谱面里没有可演奏的音符，请检查是否选错了文件")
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
                difficulty = "custom",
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
        return UserScoreImportResult(ImportedScore(meta, xml, timeline), null)
    }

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
            null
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
            null
        }
}
