import { watch } from 'vue'
import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/login',
      name: 'login',
      component: () => import('@/views/LoginView.vue'),
      meta: { public: true },
    },
    {
      path: '/',
      redirect: '/scores',
    },
    {
      path: '/scores',
      name: 'scores',
      component: () => import('@/views/ScoresView.vue'),
    },
    {
      path: '/import',
      name: 'import',
      component: () => import('@/views/ImportView.vue'),
    },
    {
      path: '/releases',
      name: 'releases',
      component: () => import('@/views/ReleasesView.vue'),
    },
    {
      path: '/backup',
      name: 'backup',
      component: () => import('@/views/BackupView.vue'),
    },
  ],
})

let watchingAuth = false
router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (!watchingAuth) {
    watchingAuth = true
    watch(() => auth.isLoggedIn, (loggedIn) => {
      if (!loggedIn && !router.currentRoute.value.meta.public) void router.replace({ name: 'login' })
    })
  }
  await auth.restoreSession()
  if (!to.meta.public && !auth.isLoggedIn) {
    return { name: 'login' }
  }
})

export default router
