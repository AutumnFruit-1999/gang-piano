package com.gang.piano.domain

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.InputStream
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToLong

/**
 * MusicXML → ScoreTimeline。
 *
 * 时间轴先以「四分音符数」为中间单位累计，最后按 tempo 分段积分成毫秒。
 * 这样 divisions 变化、backup/forward、和弦三件事不会互相干扰。
 */
class MusicXmlParser {
    fun parse(input: InputStream): ScoreTimeline {
        val text = input.bufferedReader().use { it.readText() }
        return parseString(text)
    }

    fun parseString(xml: String): ScoreTimeline {
        val root = parseXml(xml)

        if (root.tagName != "score-partwise") {
            throw MusicXmlException("格式不支持：只支持 MusicXML partwise 格式（当前是 ${root.tagName}）")
        }

        val parts = childElements(root, "part")
        if (parts.isEmpty()) {
            throw MusicXmlException("谱面缺少声部（part），无法生成时间轴")
        }

        val part = parts.first()
        val measureNodes = childElements(part, "measure")
        if (measureNodes.isEmpty()) {
            throw MusicXmlException("谱面里没有小节，可能是空文件或已损坏")
        }

        var divisions = 1.0
        var beatsPerMeasure = 4
        var cursor = 0.0
        var hasFingering = false
        var hasPedal = false

        val rawNotes = mutableListOf<RawNote>()
        val measureStarts = mutableListOf<Double>()
        val measureEnds = mutableListOf<Double>()
        val measureBeats = mutableListOf<Int>()
        val tempoChanges = mutableListOf<TempoChange>()
        val pedalMarks = mutableListOf<PedalMark>()
        val lastStartByVoice = mutableMapOf<Int, Double>()

        for ((index, measure) in measureNodes.withIndex()) {
            val measureStart = cursor

            for (child in elementChildren(measure)) {
                when (child.tagName) {
                    "attributes" -> {
                        childElements(child, "divisions").firstOrNull()?.textContent?.let {
                            it.trim().toDoubleOrNull()?.let { d -> if (d > 0) divisions = d }
                        }
                        childElements(child, "time").firstOrNull()?.let { time ->
                            childElements(time, "beats").firstOrNull()?.textContent?.let { b ->
                                b.trim().toIntOrNull()?.let { beatsPerMeasure = it }
                            }
                        }
                    }

                    "direction" -> {
                        childElements(child, "sound")
                            .firstOrNull()
                            ?.getAttribute("tempo")
                            ?.toDoubleOrNull()
                            ?.let { t -> if (t > 0) tempoChanges.add(TempoChange(cursor, t)) }
                        val pedalNode = child.getElementsByTagName("pedal").item(0)
                        if (pedalNode != null) {
                            hasPedal = true
                            val type = (pedalNode as Element).getAttribute("type")?.trim().orEmpty()
                            if (type == "start" || type == "stop") {
                                pedalMarks.add(PedalMark(cursor, type == "start"))
                            }
                        }
                    }

                    "backup" -> {
                        val d =
                            childElements(child, "duration")
                                .firstOrNull()
                                ?.textContent
                                ?.toDoubleOrNull() ?: 0.0
                        cursor -= d / divisions
                    }

                    "forward" -> {
                        val d =
                            childElements(child, "duration")
                                .firstOrNull()
                                ?.textContent
                                ?.toDoubleOrNull() ?: 0.0
                        cursor += d / divisions
                    }

                    "note" -> {
                        // 装饰音不占时间，直接跳过
                        if (childElements(child, "chord").isEmpty() &&
                            childElements(child, "grace").isNotEmpty()
                        ) {
                            continue
                        }

                        val quarters =
                            (
                                childElements(child, "duration")
                                    .firstOrNull()
                                    ?.textContent
                                    ?.toDoubleOrNull() ?: 0.0
                            ) / divisions
                        val isChord = childElements(child, "chord").isNotEmpty()
                        val isRest = childElements(child, "rest").isNotEmpty()

                        val voice =
                            childElements(child, "voice")
                                .firstOrNull()
                                ?.textContent
                                ?.trim()
                                ?.toIntOrNull() ?: 1

                        val start: Double
                        if (isChord) {
                            start = lastStartByVoice[voice] ?: cursor
                        } else {
                            start = cursor
                            lastStartByVoice[voice] = start
                            cursor += quarters
                        }

                        if (isRest) continue

                        val pitch = childElements(child, "pitch").firstOrNull() ?: continue
                        val step = childElements(pitch, "step").firstOrNull()?.textContent?.trim() ?: continue
                        val octave =
                            childElements(pitch, "octave")
                                .firstOrNull()
                                ?.textContent
                                ?.trim()
                                ?.toIntOrNull() ?: continue
                        val alter =
                            childElements(pitch, "alter")
                                .firstOrNull()
                                ?.textContent
                                ?.trim()
                                ?.toIntOrNull() ?: 0

                        val midi = midiOf(step, alter, octave)
                        if (midi !in 0..127) continue

                        val staff =
                            childElements(child, "staff")
                                .firstOrNull()
                                ?.textContent
                                ?.trim()
                                ?.toIntOrNull() ?: 1

                        // 指法嵌在 notations/technical 下面，得往深了找
                        val fingeringNode = child.getElementsByTagName("fingering").item(0)
                        val fingering =
                            fingeringNode
                                ?.textContent
                                ?.trim()
                                ?.toIntOrNull()
                                ?.takeIf { it in 1..5 }
                        if (fingering != null) hasFingering = true

                        rawNotes.add(
                            RawNote(
                                startQuarter = start,
                                durationQuarter = quarters,
                                midi = midi,
                                hand = if (staff >= 2) Hand.LEFT else Hand.RIGHT,
                                fingering = fingering,
                                measureIndex = index,
                                voice = voice,
                                order = rawNotes.size,
                            ),
                        )
                    }
                }
            }

            measureStarts.add(measureStart)
            measureEnds.add(cursor)
            measureBeats.add(beatsPerMeasure)
        }

        if (rawNotes.isEmpty()) {
            throw MusicXmlException("谱面里没有可用音符，可能缺少音高信息")
        }

        val tempoMap = TempoMap(tempoChanges)

        val pedalSegments = mutableListOf<PedalSegment>()
        var pedalStartQuarter: Double? = null
        for (mark in pedalMarks.sortedBy { it.quarter }) {
            if (mark.start && pedalStartQuarter == null) {
                pedalStartQuarter = mark.quarter
            } else if (!mark.start && pedalStartQuarter != null) {
                val from = tempoMap.msAt(pedalStartQuarter)
                val to = tempoMap.msAt(mark.quarter)
                if (to > from) pedalSegments.add(PedalSegment(from, to))
                pedalStartQuarter = null
            }
        }
        if (pedalStartQuarter != null) {
            val from = tempoMap.msAt(pedalStartQuarter)
            val end = rawNotes.maxOfOrNull { tempoMap.msAt(it.startQuarter + it.durationQuarter) } ?: from
            if (end > from) pedalSegments.add(PedalSegment(from, end))
        }

        // 同一时刻的音保持谱面书写顺序，和弦上下位置因此和谱面一致
        val notes =
            rawNotes.sortedWith(compareBy({ it.startQuarter }, { it.order })).map { n ->
                val startMs = tempoMap.msAt(n.startQuarter)
                val endMs = tempoMap.msAt(n.startQuarter + n.durationQuarter)
                NoteEvent(
                    startMs = startMs,
                    durationMs = maxOf(1L, endMs - startMs),
                    midi = n.midi,
                    hand = n.hand,
                    fingering = n.fingering,
                    measureIndex = n.measureIndex,
                    voice = n.voice,
                )
            }

        val measures =
            measureStarts.indices.map { i ->
                val startMs = tempoMap.msAt(measureStarts[i])
                val endMs = tempoMap.msAt(measureEnds[i])
                MeasureInfo(
                    index = i,
                    startMs = startMs,
                    durationMs = maxOf(1L, endMs - startMs),
                    beats = measureBeats[i],
                )
            }

        return ScoreTimeline(
            notes = notes,
            measures = measures,
            bpm = tempoMap.bpmAt(0.0),
            durationMs = notes.maxOf { it.endMs },
            hasFingering = hasFingering,
            hasPedal = hasPedal,
            pedalSegments = pedalSegments,
        )
    }

    private fun parseXml(xml: String): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        // 用户导入的是第三方文件，关掉外部实体，避免 XXE 和联网取 DTD
        runCatching {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }

        val builder =
            try {
                factory.newDocumentBuilder()
            } catch (e: Exception) {
                throw MusicXmlException("解析器初始化失败：${e.message}", e)
            }
        // 谱面带 DOCTYPE 时，喂一个空 DTD，避免联网卡住
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }

        val doc =
            try {
                builder.parse(InputSource(StringReader(xml)))
            } catch (e: Exception) {
                throw MusicXmlException("谱面损坏，XML 无法解析：${e.message}", e)
            }
        return doc.documentElement ?: throw MusicXmlException("谱面内容为空")
    }

    private fun elementChildren(el: Element): List<Element> {
        val out = mutableListOf<Element>()
        val nodes = el.childNodes
        for (i in 0 until nodes.length) {
            val n = nodes.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) out.add(n as Element)
        }
        return out
    }

    private fun childElements(
        el: Element,
        tag: String,
    ): List<Element> = elementChildren(el).filter { it.tagName == tag }

    private fun midiOf(
        step: String,
        alter: Int,
        octave: Int,
    ): Int {
        val base =
            when (step) {
                "C" -> 0
                "D" -> 2
                "E" -> 4
                "F" -> 5
                "G" -> 7
                "A" -> 9
                "B" -> 11
                else -> return -1
            }
        return (octave + 1) * 12 + base + alter
    }

    private data class RawNote(
        val startQuarter: Double,
        val durationQuarter: Double,
        val midi: Int,
        val hand: Hand,
        val fingering: Int?,
        val measureIndex: Int,
        val voice: Int,
        val order: Int,
    )

    private data class TempoChange(
        val quarter: Double,
        val bpm: Double,
    )

    private data class PedalMark(
        val quarter: Double,
        val start: Boolean,
    )

    /** 分段积分的速度表：一个四分音符 = 60000/bpm 毫秒。 */
    private class TempoMap(
        changes: List<TempoChange>,
    ) {
        private val points: List<TempoChange>

        init {
            val sorted = changes.filter { it.bpm > 0 }.sortedBy { it.quarter }
            points =
                if (sorted.isEmpty() || sorted.first().quarter > 0.0) {
                    listOf(TempoChange(0.0, 120.0)) + sorted
                } else {
                    sorted
                }
        }

        fun bpmAt(quarter: Double): Double {
            var current = points.first().bpm
            for (p in points) {
                if (p.quarter <= quarter) current = p.bpm else break
            }
            return current
        }

        fun msAt(quarter: Double): Long {
            if (quarter <= 0.0) return 0L
            var ms = 0.0
            var prev = 0.0
            var bpm = points.first().bpm
            for (p in points) {
                if (p.quarter <= 0.0) {
                    bpm = p.bpm
                    continue
                }
                if (p.quarter >= quarter) break
                ms += (p.quarter - prev) * 60000.0 / bpm
                prev = p.quarter
                bpm = p.bpm
            }
            ms += (quarter - prev) * 60000.0 / bpm
            return ms.roundToLong()
        }
    }
}
