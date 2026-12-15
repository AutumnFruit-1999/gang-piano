import { defineStore } from 'pinia'
import { ref, watch } from 'vue'

const THEME_KEY = 'piano-admin-theme'

export const useUiStore = defineStore('ui', () => {
  const isDark = ref(localStorage.getItem(THEME_KEY) === 'dark')

  function toggle() {
    isDark.value = !isDark.value
  }

  watch(
    isDark,
    (dark) => {
      document.documentElement.classList.toggle('dark', dark)
      localStorage.setItem(THEME_KEY, dark ? 'dark' : 'light')
    },
    { immediate: true },
  )

  return { isDark, toggle }
})
