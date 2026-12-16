package com.gang.piano.domain.musicxml

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.xml.sax.InputSource
import java.io.IOException
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

class XmlDocumentTest {
    private val xml =
        """
        <score-partwise>
          <part id="P1">
            <measure number="1">
              <note><pitch><step>C</step><octave>4</octave></pitch></note>
            </measure>
          </part>
        </score-partwise>
        """.trimIndent()

    private fun loaded() = (XmlDocument.load(xml) as Outcome.Success).value

    @Test
    fun `根节点标签`() {
        assertEquals("score-partwise", loaded().rootTag)
    }

    @Test
    fun `按标签名找直接子元素`() {
        val doc = loaded()

        assertEquals(1, doc.children(doc.root, "part").size)
        assertEquals(0, doc.children(doc.root, "measure").size)
        assertEquals(1, doc.children(doc.root).size)

        assertEquals("P1", doc.child(doc.root, "part")?.getAttribute("id"))
        assertNull(doc.child(doc.root, "measure"))
    }

    @Test
    fun `任意深度找后代`() {
        val doc = loaded()

        assertEquals("C", doc.descendant(doc.root, "step")?.textContent)
        assertNull(doc.descendant(doc.root, "fingering"))
    }

    @Test
    fun `解析结果没有根节点时报 EmptyDocument`() {
        // 真实解析器遇到「只有注释」的文档会直接抛 SAXException，走不到这条分支，
        // 所以这里造一个 documentElement 为 null 的 Document。
        val document = mockk<Document>(relaxed = true)
        every { document.documentElement } returns null
        val builder = mockk<DocumentBuilder>(relaxed = true)
        every { builder.parse(any<InputSource>()) } returns document
        val factory = mockk<DocumentBuilderFactory>(relaxed = true)
        every { factory.newDocumentBuilder() } returns builder

        mockkStatic(DocumentBuilderFactory::class)
        try {
            every { DocumentBuilderFactory.newInstance() } returns factory

            val outcome = XmlDocument.load(xml)

            assertEquals(
                AppError.Parse(ParseReason.MusicXml.EmptyDocument),
                (outcome as Outcome.Failure).error,
            )
        } finally {
            unmockkStatic(DocumentBuilderFactory::class)
        }
    }

    @Test
    fun `带 DOCTYPE 的谱面不会去联网拉 DTD`() {
        // 第三方谱面常带 DOCTYPE。外部 DTD 必须被挡住，否则解析会卡在网络上，
        // 更糟的是能被 XXE 读本地文件。
        val withDoctype =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE score-partwise SYSTEM "http://example.invalid/score.dtd">
            <score-partwise>
              <part id="P1">
                <measure number="1"/>
              </part>
            </score-partwise>
            """.trimIndent()

        val doc = (XmlDocument.load(withDoctype) as Outcome.Success).value

        assertEquals("score-partwise", doc.rootTag)
        assertEquals(1, doc.children(doc.root, "part").size)
    }

    @Test
    fun `内联 DTD 里的外部实体不会被展开`() {
        val withEntity =
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE score-partwise [
              <!ENTITY secret SYSTEM "file:///etc/hostname">
            ]>
            <score-partwise>
              <part id="P1">
                <measure number="1">&secret;</measure>
              </part>
            </score-partwise>
            """.trimIndent()

        val doc = (XmlDocument.load(withEntity) as Outcome.Success).value
        val measure = doc.descendant(doc.root, "measure")

        // 外部实体被关掉，引用处不能被替换成文件内容
        assertEquals("", measure?.textContent)
    }

    @Test
    fun `非法 XML 报 MalformedXml`() {
        val outcome = XmlDocument.load("<score-partwise>")

        val reason = ((outcome as Outcome.Failure).error as AppError.Parse).reason
        assertTrue(reason is ParseReason.MusicXml.MalformedXml)
    }

    @Test
    fun `平台不支持解析器特性名时靠拦截兜底继续解析`() {
        // Android 自带解析器不认识 Xerces 特性名，setFeature 全部抛异常。
        // 这时不能拒绝解析（真机上任何谱面都打不开），外部实体改由
        // EntityResolver 返回空源拦截，见 XmlDocument.hardenedFactory。
        val factory = mockk<DocumentBuilderFactory>(relaxed = true)
        every { factory.setFeature(any(), any()) } throws ParserConfigurationException("不支持")

        mockkStatic(DocumentBuilderFactory::class)
        try {
            every { DocumentBuilderFactory.newInstance() } returns factory

            val outcome = XmlDocument.load(xml)

            assertTrue(outcome is Outcome.Success)
        } finally {
            unmockkStatic(DocumentBuilderFactory::class)
        }
    }

    @Test
    fun `解析器初始化失败时报 ParserInitFailed`() {
        val factory = mockk<DocumentBuilderFactory>(relaxed = true)
        every { factory.newDocumentBuilder() } throws ParserConfigurationException("初始化失败")

        mockkStatic(DocumentBuilderFactory::class)
        try {
            every { DocumentBuilderFactory.newInstance() } returns factory

            val outcome = XmlDocument.load(xml)
            val reason = ((outcome as Outcome.Failure).error as AppError.Parse).reason

            assertTrue(reason is ParseReason.MusicXml.ParserInitFailed)
        } finally {
            unmockkStatic(DocumentBuilderFactory::class)
        }
    }

    @Test
    fun `读取抛 IOException 时报 MalformedXml`() {
        val builder = mockk<DocumentBuilder>(relaxed = true)
        every { builder.parse(any<InputSource>()) } throws IOException("读不了")
        val factory = mockk<DocumentBuilderFactory>(relaxed = true)
        every { factory.newDocumentBuilder() } returns builder

        mockkStatic(DocumentBuilderFactory::class)
        try {
            every { DocumentBuilderFactory.newInstance() } returns factory

            val outcome = XmlDocument.load(xml)
            val reason = ((outcome as Outcome.Failure).error as AppError.Parse).reason

            assertTrue(reason is ParseReason.MusicXml.MalformedXml)
        } finally {
            unmockkStatic(DocumentBuilderFactory::class)
        }
    }
}
