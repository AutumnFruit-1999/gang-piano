import { defineConfig, devices } from '@playwright/test'

/**
 * Playwright e2e 配置
 * 需要先启动 Server (port 9999) 和 Web (port 5173)
 */
export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  retries: 1,
  use: {
    baseURL: 'http://localhost:5173',
    trace: 'on-first-retry',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: { ...devices['Desktop Chrome'] },
    },
  ],
  webServer: [
    {
      command: 'cd ../server && python3 -m uvicorn app.main:app --port 9999',
      port: 9999,
      reuseExistingServer: !process.env.CI,
      timeout: 15_000,
    },
    {
      command: 'npm run dev',
      port: 5173,
      reuseExistingServer: !process.env.CI,
      timeout: 10_000,
    },
  ],
})
