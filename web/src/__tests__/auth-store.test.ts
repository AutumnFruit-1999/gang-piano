import { describe, it, expect, beforeEach, vi } from 'vitest'
import { setActivePinia, createPinia } from 'pinia'
import { useAuthStore } from '@/stores/auth'
import { api } from '@/api'
const mockFetch = vi.fn()
vi.stubGlobal('fetch', mockFetch)
const success = (data: unknown) => ({ ok: true, json: async () => data })
const unauthorized = () => ({ ok: false, status: 401, json: async () => ({ detail: '会话过期' }) })

describe('cookie session', () => {
  beforeEach(() => { setActivePinia(createPinia()); localStorage.clear(); mockFetch.mockReset() })
  it('删除旧的本地凭据并向服务器恢复身份', async () => {
    localStorage.setItem('piano-admin-token', 'stale')
    mockFetch.mockResolvedValueOnce(success({ username: 'admin' }))
    const auth = useAuthStore()
    expect(auth.isLoggedIn).toBe(false)
    await auth.restoreSession()
    expect(auth.username).toBe('admin')
    expect(localStorage.getItem('piano-admin-token')).toBeNull()
  })
  it('会话过期清除登录状态', async () => {
    mockFetch.mockResolvedValueOnce(success({ username: 'admin', token: 'never-store' }))
    const auth = useAuthStore()
    await auth.login('admin', 'pass')
    expect(auth.isLoggedIn).toBe(true)
    expect(localStorage.length).toBe(0)
    mockFetch.mockResolvedValueOnce(unauthorized())
    await expect(api.get('/scores')).rejects.toThrow('会话过期')
    expect(auth.isLoggedIn).toBe(false)
  })
  it('暂时网络错误保留重试恢复机会', async () => {
    const auth = useAuthStore()
    mockFetch.mockRejectedValueOnce(new Error('offline'))
    await expect(auth.restoreSession()).rejects.toThrow('offline')
    expect(auth.checked).toBe(false)
    mockFetch.mockResolvedValueOnce(success({ username: 'admin' }))
    await auth.restoreSession()
    expect(auth.isLoggedIn).toBe(true)
  })
  it('未登录恢复与失败登录均保留匿名状态', async () => {
    const auth = useAuthStore()
    mockFetch.mockResolvedValueOnce(unauthorized())
    await auth.restoreSession()
    mockFetch.mockResolvedValueOnce(unauthorized())
    await expect(auth.login('admin', 'wrong')).rejects.toThrow()
    expect(auth.isLoggedIn).toBe(false)
  })
  it('退出后清除会话', async () => {
    const auth = useAuthStore()
    mockFetch.mockResolvedValueOnce(success({ username: 'admin' }))
    await auth.restoreSession()
    mockFetch.mockResolvedValueOnce({ ok: true, status: 204 })
    await auth.logout()
    expect(auth.isLoggedIn).toBe(false)
  })
})
