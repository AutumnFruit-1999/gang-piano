import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { api, ApiError } from '@/api'
import { onSessionExpired } from '@/api/client'
import type { LoginResponse } from '@/api'

export const useAuthStore = defineStore('auth', () => {
  // Migrate away from script-readable credentials. The server owns the cookie.
  localStorage.removeItem('piano-admin-token')
  localStorage.removeItem('piano-admin-username')
  const username = ref('')
  const checked = ref(false)
  const isLoggedIn = computed(() => !!username.value)
  let restoring: Promise<void> | undefined

  function clearSession() {
    username.value = ''
    checked.value = true
  }
  onSessionExpired(clearSession)

  async function restoreSession() {
    if (checked.value) return
    if (!restoring) restoring = (async () => {
      try {
        const user = await api.get<{ username: string }>('/auth/me')
        username.value = user.username
        checked.value = true
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) clearSession()
        else throw error
      } finally {
        restoring = undefined
      }
    })()
    await restoring
  }

  async function login(user: string, pass: string) {
    const result = await api.post<LoginResponse>('/auth/login', { username: user, password: pass })
    username.value = result.username
    checked.value = true
  }

  async function logout() {
    try { await api.post('/auth/logout') }
    catch (error) { if (!(error instanceof ApiError && error.status === 401)) throw error }
    clearSession()
  }

  return { username, isLoggedIn, checked, restoreSession, login, logout, clearSession }
})
