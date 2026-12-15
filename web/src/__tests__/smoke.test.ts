import { describe, it, expect } from 'vitest'

describe('toolchain smoke test', () => {
  it('vitest runs in happy-dom environment', () => {
    expect(typeof document).toBe('object')
    expect(typeof window).toBe('object')
  })

  it('typescript works', () => {
    const greeting: string = '钢琴曲库后台'
    expect(greeting).toContain('钢琴')
  })
})
