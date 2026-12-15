import { test, expect } from '@playwright/test'

test.describe('导航', () => {
  test.beforeEach(async ({ page }) => {
    // 登录
    await page.goto('/login')
    await page.fill('input[placeholder="请输入用户名"]', 'admin')
    await page.fill('input[placeholder="请输入密码"]', 'admin123')
    await page.click('button:has-text("登录")')
    await expect(page).toHaveURL(/\/scores/)
  })

  test('顶栏导航链接正确', async ({ page }) => {
    // 曲目
    await page.click('a:has-text("曲目")')
    await expect(page).toHaveURL(/\/scores/)
    await expect(page.locator('h2:has-text("曲目管理")')).toBeVisible()

    // 导入
    await page.click('a:has-text("导入")')
    await expect(page).toHaveURL(/\/import/)
    await expect(page.locator('h2:has-text("导入管理")')).toBeVisible()

    // 发布
    await page.click('a:has-text("发布")')
    await expect(page).toHaveURL(/\/releases/)
    await expect(page.locator('h2:has-text("发布管理")')).toBeVisible()

    // 备份
    await page.click('a:has-text("备份")')
    await expect(page).toHaveURL(/\/backup/)
    await expect(page.locator('h2:has-text("备份管理")')).toBeVisible()
  })

  test('暗色模式切换', async ({ page }) => {
    // 点击暗色模式按钮
    await page.click('button.btn-theme')

    // 验证 html 有 dark 类
    const isDark = await page.evaluate(() => document.documentElement.classList.contains('dark'))
    expect(isDark).toBe(true)

    // 再点一次切回明色
    await page.click('button.btn-theme')
    const isLight = await page.evaluate(() => !document.documentElement.classList.contains('dark'))
    expect(isLight).toBe(true)
  })
})
