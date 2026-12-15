import { describe, it, expect } from 'vitest'
import { brand, light, dark, radius } from '@/theme/tokens'
import { themeOverrides } from '@/theme/overrides'

describe('theme tokens', () => {
  it('品牌色 — 对齐 Android 端', () => {
    expect(brand.primary).toBe('#C20C0C')
    expect(brand.accent).toBe('#E03A3A')
  })

  it('明色面板', () => {
    expect(light.bg).toBe('#F5F5F5')
    expect(light.card).toBe('#FFFFFF')
  })

  it('暗色面板', () => {
    expect(dark.bg).toBe('#121212')
    expect(dark.card).toBe('#1E1E1E')
  })

  it('圆角', () => {
    expect(radius.md).toBe('12px')
  })
})

describe('themeOverrides', () => {
  it('注入品牌主色', () => {
    expect(themeOverrides.common?.primaryColor).toBe('#C20C0C')
  })

  it('按钮使用品牌色', () => {
    expect(themeOverrides.Button?.colorPrimary).toBe('#C20C0C')
  })

  it('圆角 12px', () => {
    expect(themeOverrides.common?.borderRadius).toBe('12px')
  })
})
