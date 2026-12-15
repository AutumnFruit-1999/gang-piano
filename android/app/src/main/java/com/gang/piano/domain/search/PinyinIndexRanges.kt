// 由 tools/gen_pinyin_index.py 生成，勿手改。
// GB2312 一级汉字（3755 字）按拼音排序的编码边界 → 首字母映射。
package com.gang.piano.domain.search

/**
 * GB2312 编码空间中各拼音首字母的起始编码值（高字节 shl 8 or 低字节）。
 * 共 23 个边界，覆盖 A-Z（无 I/U/V）。
 * 查找时：将 Unicode 字符编码为 GB2312，组合为 int，二分查找此数组。
 */
internal val GB2312_BOUNDARIES: IntArray =
    intArrayOf(
        0xB0A1, // A — 起始字「啊」
        0xB0C5, // B — 起始字「芭」
        0xB2C1, // C — 起始字「擦」
        0xB4EE, // D — 起始字「搭」
        0xB6EA, // E — 起始字「蛾」
        0xB7A2, // F — 起始字「发」
        0xB8C1, // G — 起始字「噶」
        0xB9FE, // H — 起始字「哈」
        0xBBF7, // J — 起始字「击」
        0xBFA6, // K — 起始字「喀」
        0xC0AC, // L — 起始字「垃」
        0xC2E8, // M — 起始字「妈」
        0xC4C3, // N — 起始字「拿」
        0xC5B6, // O — 起始字「哦」
        0xC5BE, // P — 起始字「啪」
        0xC6DA, // Q — 起始字「期」
        0xC8BB, // R — 起始字「然」
        0xC8F6, // S — 起始字「撒」
        0xCBFA, // T — 起始字「塌」
        0xCDDA, // W — 起始字「挖」
        0xCEF4, // X — 起始字「昔」
        0xD1B9, // Y — 起始字「压」
        0xD4D1, // Z — 起始字「匝」
    )

/** 与 [GB2312_BOUNDARIES] 一一对应的拼音首字母。 */
internal const val GB2312_LETTERS: String = "ABCDEFGHJKLMNOPQRSTWXYZ"

/** GB2312 一级汉字区的编码范围。 */
internal const val GB2312_LEVEL1_START: Int = 0xB0A1
internal const val GB2312_LEVEL1_END: Int = 0xD7F9
