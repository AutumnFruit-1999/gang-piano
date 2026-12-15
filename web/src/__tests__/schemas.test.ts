import { describe, it, expect } from 'vitest'
import { scoreFormSchema } from '@/schemas/score'

describe('scoreFormSchema', () => {
  it('通过 — 最小合法输入', () => {
    const result = scoreFormSchema.safeParse({ title: '小星星' })
    expect(result.success).toBe(true)
  })

  it('失败 — 标题为空', () => {
    const result = scoreFormSchema.safeParse({ title: '' })
    expect(result.success).toBe(false)
  })

  it('失败 — 标题过长', () => {
    const result = scoreFormSchema.safeParse({ title: 'a'.repeat(201) })
    expect(result.success).toBe(false)
  })

  it('通过 — 完整表单', () => {
    const result = scoreFormSchema.safeParse({
      title: '月光奏鸣曲',
      composer: '贝多芬',
      arranger: '编曲者',
      difficulty: 'advanced',
      keySignature: 'C# minor',
      timeSignature: '4/4',
      bpm: 60,
      durationSec: 300,
      pitchLow: 36,
      pitchHigh: 96,
      copyright: 'Public Domain',
      sortWeight: 1,
      tags: '古典, 练习曲',
    })
    expect(result.success).toBe(true)
  })

  it('失败 — BPM 过低', () => {
    const result = scoreFormSchema.safeParse({ title: '测试', bpm: 10 })
    expect(result.success).toBe(false)
  })

  it('失败 — BPM 过高', () => {
    const result = scoreFormSchema.safeParse({ title: '测试', bpm: 500 })
    expect(result.success).toBe(false)
  })

  it('通过 — BPM 边界值 20', () => {
    const result = scoreFormSchema.safeParse({ title: '测试', bpm: 20 })
    expect(result.success).toBe(true)
  })

  it('通过 — BPM 边界值 300', () => {
    const result = scoreFormSchema.safeParse({ title: '测试', bpm: 300 })
    expect(result.success).toBe(true)
  })

  it('失败 — 音高超 MIDI 范围', () => {
    const result = scoreFormSchema.safeParse({ title: '测试', pitchHigh: 200 })
    expect(result.success).toBe(false)
  })
})
