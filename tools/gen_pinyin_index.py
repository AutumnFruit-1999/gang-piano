#!/usr/bin/env python3
"""
从 GB2312 一级汉字区（0xB0A1 – 0xD7F9）生成拼音首字母查找数据。

GB2312 一级汉字按拼音序排列，所以查找首字母只需：
1. 将 Unicode 字符编码为 GB2312（2 字节）
2. 将 2 字节组合为 int（高字节 << 8 | 低字节）
3. 在 GB2312 编码空间的边界表中二分查找

输出：
  - stdout: PinyinIndexRanges.kt（Kotlin 源文件，含 GB2312 边界数组）
  - tools/pinyin_first_char.txt（3755 行 "字\\t首字母"，测试用）
"""

import os
import sys

# GB2312 一级汉字按拼音首字母的起始编码（高字节 << 8 | 低字节）。
# 这是公开标准数据：GB2312-80 一级字区按拼音排列。
GB2312_LETTER_BOUNDARIES = [
    (0xB0A1, 'A'),  # 啊
    (0xB0C5, 'B'),  # 芭
    (0xB2C1, 'C'),  # 擦
    (0xB4EE, 'D'),  # 搭
    (0xB6EA, 'E'),  # 蛾
    (0xB7A2, 'F'),  # 发
    (0xB8C1, 'G'),  # 噶
    (0xB9FE, 'H'),  # 哈
    (0xBBF7, 'J'),  # 击
    (0xBFA6, 'K'),  # 喀
    (0xC0AC, 'L'),  # 垃
    (0xC2E8, 'M'),  # 妈
    (0xC4C3, 'N'),  # 拿
    (0xC5B6, 'O'),  # 哦
    (0xC5BE, 'P'),  # 啪
    (0xC6DA, 'Q'),  # 期
    (0xC8BB, 'R'),  # 然
    (0xC8F6, 'S'),  # 撒
    (0xCBFA, 'T'),  # 塌
    (0xCDDA, 'W'),  # 挖
    (0xCEF4, 'X'),  # 昔
    (0xD1B9, 'Y'),  # 压
    (0xD4D1, 'Z'),  # 匝
]


def decode_gb2312_level1():
    """解码 GB2312 一级汉字区（区位码 16-55）的所有字符。"""
    chars = []
    for qu in range(0xB0, 0xD8):
        for wei in range(0xA1, 0xFF):
            if qu == 0xD7 and wei >= 0xFA:
                break
            byte_seq = bytes([qu, wei])
            try:
                ch = byte_seq.decode('gb2312')
                code = (qu << 8) | wei
                chars.append((code, ch))
            except (UnicodeDecodeError, ValueError):
                pass
    return chars


def lookup_letter(gb_code):
    """根据 GB2312 编码查找拼音首字母。"""
    result = '?'
    for boundary, letter in GB2312_LETTER_BOUNDARIES:
        if gb_code >= boundary:
            result = letter
        else:
            break
    return result


def main():
    chars = decode_gb2312_level1()
    if len(chars) != 3755:
        print(f"WARNING: expected 3755 chars, got {len(chars)}", file=sys.stderr)

    # 输出测试文件
    script_dir = os.path.dirname(os.path.abspath(__file__))
    txt_path = os.path.join(script_dir, "pinyin_first_char.txt")
    with open(txt_path, 'w', encoding='utf-8') as f:
        for code, ch in chars:
            letter = lookup_letter(code)
            f.write(f"{ch}\t{letter}\n")
    print(f"Wrote {len(chars)} entries to {txt_path}", file=sys.stderr)

    # 输出 Kotlin 文件
    print("// 由 tools/gen_pinyin_index.py 生成，勿手改。")
    print("// GB2312 一级汉字（3755 字）按拼音排序的编码边界 → 首字母映射。")
    print("package com.gang.piano.domain.search")
    print()
    print("/**")
    print(" * GB2312 编码空间中各拼音首字母的起始编码值（高字节 shl 8 or 低字节）。")
    print(f" * 共 {len(GB2312_LETTER_BOUNDARIES)} 个边界，覆盖 A-Z（无 I/U/V）。")
    print(" * 查找时：将 Unicode 字符编码为 GB2312，组合为 int，二分查找此数组。")
    print(" */")
    print("internal val GB2312_BOUNDARIES: IntArray = intArrayOf(")
    for gb_code, letter in GB2312_LETTER_BOUNDARIES:
        # 解码边界字
        byte_seq = bytes([gb_code >> 8, gb_code & 0xFF])
        ch = byte_seq.decode('gb2312')
        print(f"    0x{gb_code:04X}, // {letter} — 起始字「{ch}」")
    print(")")
    print()
    print("/** 与 [GB2312_BOUNDARIES] 一一对应的拼音首字母。 */")
    letters_str = ''.join(letter for _, letter in GB2312_LETTER_BOUNDARIES)
    print(f'internal const val GB2312_LETTERS: String = "{letters_str}"')
    print()
    print("/** GB2312 一级汉字区的编码范围。 */")
    print(f"internal const val GB2312_LEVEL1_START: Int = 0x{chars[0][0]:04X}")
    print(f"internal const val GB2312_LEVEL1_END: Int = 0x{chars[-1][0]:04X}")


if __name__ == '__main__':
    main()
