import type { GlobalThemeOverrides } from 'naive-ui'
import { brand, radius } from './tokens'

/**
 * Naive UI themeOverrides — 类型化注入，不写 CSS 覆盖
 */
export const themeOverrides: GlobalThemeOverrides = {
  common: {
    primaryColor: brand.primary,
    primaryColorHover: brand.primaryHover,
    primaryColorPressed: brand.primaryPressed,
    primaryColorSuppl: brand.primarySuppl,
    borderRadius: radius.md,
    borderRadiusSmall: radius.sm,
  },
  Button: {
    textColorPrimary: '#FFFFFF',
    colorPrimary: brand.primary,
    colorHoverPrimary: brand.primaryHover,
    colorPressedPrimary: brand.primaryPressed,
    borderRadiusMedium: radius.md,
  },
  Card: {
    borderRadius: radius.md,
  },
  DataTable: {
    borderRadius: radius.md,
  },
  Input: {
    borderRadius: radius.md,
  },
  Dialog: {
    borderRadius: radius.md,
  },
}
