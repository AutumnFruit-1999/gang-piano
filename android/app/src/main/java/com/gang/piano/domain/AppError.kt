package com.gang.piano.domain

/**
 * 全 App 统一的错误类型。
 *
 * 这里只描述「发生了什么」，不含「给用户看什么」——文案属于 UI，住在 strings.xml。
 * UI 用 `when` 穷举 [AppError]，编译器会强制每一种错误都有明确出口，
 * 不会再出现「悄悄换个实现继续跑」的兜底分支。
 */
sealed interface AppError {
    /** 网络不可达、超时、DNS 失败。 */
    data class Network(
        val cause: Throwable,
    ) : AppError

    /** 服务器返回非 2xx。 */
    data class Server(
        val code: Int,
        val body: String?,
    ) : AppError

    /** 谱面 / MIDI / JSON 内容无法解析。 */
    data class Parse(
        val reason: ParseReason,
    ) : AppError

    /** 断网时本地没有缓存。 */
    data object CacheMiss : AppError

    /** 音频输出不可用：设备占用、采样率不支持、引擎初始化失败。 */
    data class AudioUnavailable(
        val cause: Throwable,
    ) : AppError

    /** 音色库缺失、损坏或加载失败。 */
    data object SoundFontUnavailable : AppError

    /** 尚未配置服务器地址。 */
    data object ConfigMissing : AppError

    /** 本地存储空间不足。 */
    data object StorageInsufficient : AppError
}

/**
 * 解析失败的具体原因。
 *
 * 每一项都是结构化数据，不带任何展示文案：UI 层负责把它翻译成用户看得懂的话。
 * 按来源分成 [MusicXml] / [Midi] 两组，UI 映射函数可以跟着分层，不必一个 `when` 铺 20 个分支。
 */
sealed interface ParseReason {
    /** MusicXML 解析失败。 */
    sealed interface MusicXml : ParseReason {
        /** 根节点不是 `score-partwise`，比如拿到的是 `score-timewise` 或别的 XML。 */
        data class UnsupportedRoot(
            val rootTag: String,
        ) : MusicXml

        /** 谱面里没有 `part` 节点。 */
        data class UnsupportedFeature(
            val feature: String,
        ) : MusicXml

        data object NoPart : MusicXml

        /** 谱面里没有 `measure` 节点，多半是空文件。 */
        data object NoMeasure : MusicXml

        /** 有小节但一个可用音符都没有，通常是缺音高信息。 */
        data object NoNote : MusicXml

        /**
         * `note` 节点既没有 `rest` 也没有 `pitch`，或者 `pitch` 里缺 `step` / `octave`。
         *
         * 谱面本身不合法。原实现遇到这种节点直接 `continue`，等于悄悄少读几个音。
         */
        data class InvalidNote(
            val measureIndex: Int,
        ) : MusicXml

        /** 音高换算成 MIDI 编号后超出 0..127，谱面记了钢琴键盘上不存在的音。 */
        data class PitchOutOfRange(
            val midi: Int,
            val measureIndex: Int,
        ) : MusicXml

        /** 文档根节点为空。 */
        data object EmptyDocument : MusicXml

        /** XML 本身不合法。 */
        data class MalformedXml(
            val cause: Throwable,
        ) : MusicXml

        /** XML 解析器初始化失败。 */
        data class ParserInitFailed(
            val cause: Throwable,
        ) : MusicXml

        /**
         * 当前平台的 XML 解析器连兜底的外部实体防护都设置不上。
         *
         * 导入的是第三方文件，XXE 防不住就不能继续解析——这不是可以忽略的小事。
         * 单个 Xerces 特性名不被平台认识（如 Android）不属于这种情况，
         * 那时靠 EntityResolver 拦截兜底，见 XmlDocument。
         */
        data class HardeningUnsupported(
            val feature: String,
            val cause: Throwable,
        ) : MusicXml
    }

    /** 标准 MIDI 文件解析失败。 */
    sealed interface Midi : ParseReason {
        /** 缺少 `MThd` 头，不是标准 MIDI 文件。 */
        data object NotMidiFile : Midi

        /** 头部长度不合法。 */
        data class BadHeaderLength(
            val headerLength: Int,
        ) : Midi

        /** format 2（多序列）不支持。 */
        data object Format2Unsupported : Midi

        /** SMPTE 时间格式不支持，只接受 PPQ。 */
        data object SmpteUnsupported : Midi

        /** 时间分辨率不合法。 */
        data class BadDivision(
            val division: Int,
        ) : Midi

        /** 轨道长度越界，文件多半已损坏。 */
        data object BadTrackLength : Midi

        /** 数据提前结束。 */
        data object Truncated : Midi

        /** 事件缺少状态字节且没有 running status。 */
        data object MissingStatus : Midi

        /** 变长整数超过 4 字节。 */
        data object BadVariableLength : Midi

        /** 遇到不认识的 MIDI 事件。 */
        data class UnknownEvent(
            val status: Int,
        ) : Midi

        /** 音符数量超过上限。 */
        data class TooManyNotes(
            val limit: Int,
        ) : Midi

        /** 文件合法但一个音符都没有。 */
        data object NoNote : Midi
    }

    /** 某个字段的值超出允许范围。 */
    data class OutOfRange(
        val field: String,
        val value: String,
        val allowed: String,
    ) : ParseReason

    /** 用户导入文件时在解析之前就被拦下的错误。 */
    sealed interface Import : ParseReason {
        /** 文件一个字节都没有。 */
        data object EmptyFile : Import

        /** 文件超过导入上限。 */
        data class FileTooLarge(
            val bytes: Long,
            val limitBytes: Long,
        ) : Import

        /** 扩展名不在支持列表里。 */
        data class UnsupportedExtension(
            val extension: String,
        ) : Import
    }
}
