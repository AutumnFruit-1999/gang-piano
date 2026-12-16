import { defineStore } from 'pinia'
import { ref, computed } from 'vue'
import { api, ApiError } from '@/api'
import type { LoginResponse } from '@/api'

const TOKEN_KEY = 'piano-admin-token'
const USERNAME_KEY = 'piano-admin-username'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem(TOKEN_KEY) || '')
  const username = ref(localStorage.getItem(USERNAME_KEY) || '')

  const isLoggedIn = computed(() => !!token.value)

  async function login(user: string, pass: string) {
    const res = await api.post<LoginResponse>('/auth/login', {
      username: user,
      password: pass,
    })
    token.value = res.token
    username.value = res.username
    localStorage.setItem(TOKEN_KEY, res.token)
    localStorage.setItem(USERNAME_KEY, res.username)
  }

  function clearSession() {
    token.value = ''
    username.value = ''
    localStorage.removeItem(TOKEN_KEY)
    localStorage.removeItem(USERNAME_KEY)
  }

  async function logout() {
    try {
      await api.post('/auth/logout')
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 401)) throw e
    }
    clearSession()
  }

  return { token, username, isLoggedIn, login, logout, clearSession }
})
