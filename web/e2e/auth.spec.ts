import { test, expect } from '@playwright/test'

test.describe('认证流程', () => {
  test('未登录访问首页跳转到登录页', async ({ page }) => {
    await page.goto('/')
    await expect(page).toHaveURL(/\/login/)
  })

  test('登录成功跳转到曲目页', async ({ page }) => {
    await page.goto('/login')

    await page.fill('input[placeholder="请输入用户名"]', 'admin')
    await page.fill('input[placeholder="请输入密码"]', 'admin123')
    await page.click('button:has-text("登录")')

    await expect(page).toHaveURL(/\/scores/)
    await expect(page.locator('text=曲目管理')).toBeVisible()
  })

  test('登录失败显示错误', async ({ page }) => {
    await page.goto('/login')

    await page.fill('input[placeholder="请输入用户名"]', 'admin')
    await page.fill('input[placeholder="请输入密码"]', 'wrongpassword')
    await page.click('button:has-text("登录")')

    await expect(page.locator('text=用户名或密码错误')).toBeVisible({ timeout: 5000 })
  })

  test('退出后跳转到登录页', async ({ page }) => {
    // 先登录
    await page.goto('/login')
    await page.fill('input[placeholder="请输入用户名"]', 'admin')
    await page.fill('input[placeholder="请输入密码"]', 'admin123')
    await page.click('button:has-text("登录")')
    await expect(page).toHaveURL(/\/scores/)

    // 退出
    await page.click('button:has-text("退出")')
    await expect(page).toHaveURL(/\/login/)
  })
})
