import { z } from 'zod'

/**
 * 曲目编辑 Zod Schema — 表单校验用
 * BPM: 20-300 合理范围
 * 标签: 以逗号分隔的字符串或数组
 */

export const difficulties = ['beginner', 'elementary', 'intermediate', 'advanced'] as const
export const difficultyOptions = [
  { label: '入门', value: 'beginner' },
  { label: '初级', value: 'elementary' },
  { label: '中级', value: 'intermediate' },
  { label: '高级', value: 'advanced' },
] as const

export const scoreFormSchema = z.object({
  title: z.string().min(1, '标题不能为空').max(200, '标题最多 200 字'),
  composer: z.string().optional(),
  arranger: z.string().optional(),
  difficulty: z.enum(difficulties).optional(),
  keySignature: z.string().optional(),
  timeSignature: z.string().optional(),
  bpm: z.coerce.number().min(20, 'BPM 不能低于 20').max(300, 'BPM 不能超过 300').optional(),
  durationSec: z.coerce.number().min(0).optional(),
  pitchLow: z.coerce.number().int().min(0).max(127).optional(),
  pitchHigh: z.coerce.number().int().min(0).max(127).optional(),
  copyright: z.string().optional(),
  sortWeight: z.coerce.number().int().optional(),
  tags: z.string().optional(),
})

export type ScoreFormValues = z.infer<typeof scoreFormSchema>
