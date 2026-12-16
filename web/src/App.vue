<script setup lang="ts">
import { computed, ref } from 'vue'
import { NConfigProvider, NMessageProvider, NDialogProvider, NLayout, NLayoutHeader } from 'naive-ui'
import { darkTheme } from 'naive-ui'
import { useAuthStore } from '@/stores/auth'
import { useUiStore } from '@/stores/ui'
import { useRouter } from 'vue-router'
import ChangePasswordModal from '@/components/ChangePasswordModal.vue'
import { themeOverrides } from '@/theme'
import '@/theme/variables.css'

const auth = useAuthStore()
const ui = useUiStore()
const router = useRouter()
const showChangePassword = ref(false)

const naiveTheme = computed(() => (ui.isDark ? darkTheme : null))

async function handleLogout() {
  await auth.logout()
  router.push('/login')
}
</script>

<template>
  <NConfigProvider :theme="naiveTheme" :theme-overrides="themeOverrides">
    <NMessageProvider>
      <NDialogProvider>
        <NLayout class="app">
          <NLayoutHeader v-if="auth.isLoggedIn" class="top-nav">
            <div class="nav-brand">🎹 钢琴曲库后台</div>
            <div class="nav-links">
              <RouterLink to="/scores">曲目</RouterLink>
              <RouterLink to="/import">导入</RouterLink>
              <RouterLink to="/releases">发布</RouterLink>
              <RouterLink to="/backup">备份</RouterLink>
            </div>
            <div class="nav-user">
              <button class="btn-theme" :title="ui.isDark ? '切换到明色' : '切换到暗色'" @click="ui.toggle">
                {{ ui.isDark ? '☀️' : '🌙' }}
              </button>
              <span>{{ auth.username }}</span>
              <button class="btn-logout" @click="showChangePassword = true">修改密码</button>
              <button class="btn-logout" @click="handleLogout">退出</button>
            </div>
          </NLayoutHeader>
          <main class="main-content">
            <RouterView />
          </main>
        </NLayout>
        <ChangePasswordModal v-model:show="showChangePassword" />
      </NDialogProvider>
    </NMessageProvider>
  </NConfigProvider>
</template>

<style>
* {
  margin: 0;
  padding: 0;
  box-sizing: border-box;
}

body {
  font-family:
    -apple-system,
    BlinkMacSystemFont,
    'Segoe UI',
    Roboto,
    sans-serif;
  background: var(--color-bg);
  color: var(--color-text);
}

.app {
  min-height: 100vh;
}

.top-nav {
  display: flex;
  align-items: center;
  padding: 0 1.5rem;
  height: 56px;
  background: var(--brand-primary);
  color: white;
}

.nav-brand {
  font-weight: 700;
  font-size: 1.125rem;
  margin-right: 2rem;
}

.nav-links {
  display: flex;
  gap: 1rem;
  flex: 1;
}

.nav-links a {
  color: rgba(255, 255, 255, 0.85);
  text-decoration: none;
  padding: 0.25rem 0.5rem;
  border-radius: var(--radius-sm);
}

.nav-links a:hover,
.nav-links a.router-link-active {
  color: white;
  background: rgba(255, 255, 255, 0.15);
}

.nav-user {
  display: flex;
  align-items: center;
  gap: 0.75rem;
  font-size: 0.875rem;
}

.btn-logout {
  background: rgba(255, 255, 255, 0.15);
  color: white;
  border: none;
  padding: 0.25rem 0.75rem;
  border-radius: var(--radius-sm);
  cursor: pointer;
  font-size: 0.875rem;
}

.btn-logout:hover {
  background: rgba(255, 255, 255, 0.25);
}

.btn-theme {
  background: none;
  border: none;
  cursor: pointer;
  font-size: 1.125rem;
  padding: 0.25rem;
  line-height: 1;
}

.main-content {
  max-width: 1200px;
  margin: 0 auto;
  padding: 1.5rem;
}
</style>
