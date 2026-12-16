import { describe, it, expect, beforeEach, vi } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'

const TOKEN_KEY = 'piano-admin-token'
const USERNAME_KEY = 'piano-admin-username'

const mockFetch = vi.fn()
vi.stubGlobal('fetch', mockFetch)

describe('auth store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    mockFetch.mockReset()
  })

  it('初始状态 — 未登录', () => {
    const auth = useAuthStore()
    expect(auth.isLoggedIn).toBe(false)
    expect(auth.token).toBe('')
    expect(auth.username).toBe('')
  })

  it('localStorage 恢复 token', () => {
    localStorage.setItem(TOKEN_KEY, 'test-token')
    localStorage.setItem(USERNAME_KEY, 'admin')
    const auth = useAuthStore()
    expect(auth.isLoggedIn).toBe(true)
    expect(auth.token).toBe('test-token')
    expect(auth.username).toBe('admin')
  })

  it('login 成功', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: () => Promise.resolve({ token: 'new-token', username: 'admin' }),
    })

    const auth = useAuthStore()
    await auth.login('admin', 'pass')

    expect(auth.isLoggedIn).toBe(true)
    expect(auth.token).toBe('new-token')
    expect(localStorage.getItem(TOKEN_KEY)).toBe('new-token')
  })

  it('login 失败抛出错误', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: false,
      status: 401,
      json: () => Promise.resolve({ detail: '密码错误' }),
    })

    const auth = useAuthStore()
    await expect(auth.login('admin', 'wrong')).rejects.toThrow('密码错误')
    expect(auth.isLoggedIn).toBe(false)
  })

  it('clearSession 清除本地状态', () => {
    localStorage.setItem(TOKEN_KEY, 'test-token')
    localStorage.setItem(USERNAME_KEY, 'admin')

    const auth = useAuthStore()
    auth.clearSession()

    expect(auth.isLoggedIn).toBe(false)
    expect(auth.token).toBe('')
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull()
    expect(localStorage.getItem(USERNAME_KEY)).toBeNull()
  })

  it('logout 清除状态', async () => {
    localStorage.setItem(TOKEN_KEY, 'test-token')
    localStorage.setItem(USERNAME_KEY, 'admin')

    // Mock logout API (might 401 or succeed)
    mockFetch.mockResolvedValueOnce({
      ok: true,
      status: 204,
      json: () => Promise.resolve({}),
    })

    const auth = useAuthStore()
    expect(auth.isLoggedIn).toBe(true)

    await auth.logout()
    expect(auth.isLoggedIn).toBe(false)
    expect(auth.token).toBe('')
    expect(localStorage.getItem(TOKEN_KEY)).toBeNull()
  })
})
