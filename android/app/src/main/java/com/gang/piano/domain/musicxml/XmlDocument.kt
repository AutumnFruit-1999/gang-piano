package com.gang.piano.domain.musicxml

import com.gang.piano.domain.AppError
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.flatMap
import com.gang.piano.domain.map
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.IOException
import java.io.StringReader
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException

/**
 * MusicXML 文档的安全加载与节点遍历。
 *
 * 只做两件事：把字符串变成 DOM，以及在 DOM 上按标签名找直接子元素。
 * 业务含义（哪个节点是音符、哪个是踏板）不在这里。
 *
 * 导入的是第三方文件，所以加载前必须挡住外部实体——XXE 能读本地文件、
 * 能让应用发请求。挡法分解析器特性与 EntityResolver 拦截两层，见 [hardenedFactory]。
 */
internal class XmlDocument(
    val root: Element,
) {
    val rootTag: String get() = root.tagName

    /** 直接子元素里标签名匹配的全部节点，保持文档顺序。 */
    fun children(
        parent: Element,
        tag: String,
    ): List<Element> =
        buildList {
            val nodes = parent.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName == tag) {
                    add(node)
                }
            }
        }

    /** 所有直接子元素，保持文档顺序。 */
    fun children(parent: Element): List<Element> =
        buildList {
            val nodes = parent.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) add(node as Element)
            }
        }

    /** 直接子元素里第一个匹配标签名的节点。 */
    fun child(
        parent: Element,
        tag: String,
    ): Element? = children(parent, tag).firstOrNull()

    /**
     * 往下任意深度找第一个匹配标签名的节点。
     *
     * 只用在指法（`notations/technical/fingering`）和踏板这类位置不固定的标记上。
     */
    fun descendant(
        parent: Element,
        tag: String,
    ): Element? {
        val found = parent.getElementsByTagName(tag)
        return if (found.length > 0) found.item(0) as Element else null
    }

    companion object {
        /** 关掉外部实体所需的解析器特性。缺任何一个都会放行 XXE。 */
        private val HARDENING_FEATURES =
            listOf(
                "http://apache.org/xml/features/nonvalidating/load-external-dtd",
                "http://xml.org/sax/features/external-general-entities",
                "http://xml.org/sax/features/external-parameter-entities",
            )

        fun load(xml: String): Outcome<XmlDocument> =
            hardenedFactory()
                .flatMap { factory -> builderOf(factory) }
                .flatMap { builder -> parseRoot(builder, xml) }
                .map { root -> XmlDocument(root) }

        /**
         * 关掉外部实体。XXE 能读本地文件、能让应用发请求，所以防护分两层：
         *
         * 第一层是下面这些解析器特性（JDK 支持）。但 Android 自带解析器不认识
         * Xerces 的特性名，`setFeature` 对每个都会抛 [ParserConfigurationException]——
         * 若据此拒绝解析，真机上任何谱面都打不开（模拟器实测）。所以特性关不掉
         * 不直接判死刑，改由第二层兜底。
         *
         * 第二层是平台无关的强制拦截：[builderOf] 给解析器装的 EntityResolver
         * 对一切外部 DTD/实体都返回空源，加上这里禁止展开实体引用，外部内容
         * 既拉不到也进不了文档。模拟器上用 `file://` 外部实体实测过，读不到文件。
         * 只有连兜底（禁止展开实体）都设置失败时，才返回 [ParseReason.MusicXml.HardeningUnsupported]。
         */
        private fun hardenedFactory(): Outcome<DocumentBuilderFactory> {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            for (feature in HARDENING_FEATURES) {
                try {
                    factory.setFeature(feature, false)
                } catch (ignored: ParserConfigurationException) {
                    // 平台不支持该特性名（如 Android），靠 EntityResolver 兜底，见上方说明
                }
            }
            try {
                factory.isXIncludeAware = false
            } catch (ignored: UnsupportedOperationException) {
                // Android 解析器对该开关抛此异常；其默认不处理 XInclude
            }
            try {
                factory.setExpandEntityReferences(false)
            } catch (e: UnsupportedOperationException) {
                return Outcome.Failure(
                    AppError.Parse(
                        ParseReason.MusicXml.HardeningUnsupported("expandEntityReferences", e),
                    ),
                )
            }
            return Outcome.Success(factory)
        }

        private fun builderOf(factory: DocumentBuilderFactory): Outcome<DocumentBuilder> =
            try {
                val builder = factory.newDocumentBuilder()
                // 谱面带 DOCTYPE 时喂一个空 DTD，避免联网拉取卡住
                builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
                Outcome.Success(builder)
            } catch (e: ParserConfigurationException) {
                Outcome.Failure(AppError.Parse(ParseReason.MusicXml.ParserInitFailed(e)))
            }

        private fun parseRoot(
            builder: DocumentBuilder,
            xml: String,
        ): Outcome<Element> =
            try {
                val root = builder.parse(InputSource(StringReader(xml))).documentElement
                root?.let { Outcome.Success(it) }
                    ?: Outcome.Failure(AppError.Parse(ParseReason.MusicXml.EmptyDocument))
            } catch (e: SAXException) {
                Outcome.Failure(AppError.Parse(ParseReason.MusicXml.MalformedXml(e)))
            } catch (e: IOException) {
                Outcome.Failure(AppError.Parse(ParseReason.MusicXml.MalformedXml(e)))
            }
    }
}
