import { describe, it, expect, beforeEach, vi } from 'vitest'
import { ApiError, api } from '@/api/client'

const mockFetch = vi.fn()
vi.stubGlobal('fetch', mockFetch)

describe('api client', () => {
  beforeEach(() => {
    mockFetch.mockReset()
    localStorage.clear()
  })

  it('GET 请求 — 成功', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: () => Promise.resolve([{ id: '1' }]),
    })

    const result = await api.get<{ id: string }[]>('/scores')

    expect(mockFetch).toHaveBeenCalledWith(
      '/api/scores',
      expect.objectContaining({ headers: expect.any(Object) }),
    )
    expect(result).toEqual([{ id: '1' }])
  })

  it('GET 请求 — 401 抛出 ApiError', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: false,
      status: 401,
      json: () => Promise.resolve({ detail: '请先登录' }),
    })

    try {
      await api.get('/scores')
      expect.unreachable('should have thrown')
    } catch (err) {
      expect(err).toBeInstanceOf(ApiError)
      expect((err as ApiError).status).toBe(401)
      expect((err as ApiError).detail).toBe('请先登录')
    }
  })

  it('POST 请求带 body', async () => {
    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: () => Promise.resolve({ id: 'new' }),
    })

    await api.post('/scores', { title: '测试' })

    const callArgs = mockFetch.mock.calls[0]
    expect(callArgs[0]).toBe('/api/scores')
    expect(callArgs[1].body).toBe(JSON.stringify({ title: '测试' }))
  })

  it('旧本地 token 不再覆盖 HttpOnly Cookie 会话', async () => {
    localStorage.setItem('piano-admin-token', 'my-token')

    mockFetch.mockResolvedValueOnce({
      ok: true,
      json: () => Promise.resolve({}),
    })

    await api.get('/scores')

    const callArgs = mockFetch.mock.calls[0]
    expect(callArgs[1].headers['Authorization']).toBeUndefined()
    expect(callArgs[1].credentials).toBe('include')
  })
})
