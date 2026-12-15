/**
 * 品牌 Design Token
 * 对齐 Android 端色板 — 业务代码通过 CSS 变量 / 此常量引用，禁止裸写十六进制
 */

// ─── 色板 ───
export const brand = {
  primary: '#C20C0C',
  accent: '#E03A3A',
  primaryHover: '#A50A0A',
  primaryPressed: '#8A0808',
  primarySuppl: '#E03A3A',
} as const

export const light = {
  bg: '#F5F5F5',
  card: '#FFFFFF',
  text: '#333333',
  textSecondary: '#666666',
  border: '#EEEEEE',
} as const

export const dark = {
  bg: '#121212',
  card: '#1E1E1E',
  text: '#E0E0E0',
  textSecondary: '#999999',
  border: '#333333',
} as const

// ─── 间距 & 圆角 ───
export const radius = {
  sm: '6px',
  md: '12px',
  lg: '16px',
} as const
