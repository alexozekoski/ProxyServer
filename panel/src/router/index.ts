import { createRouter, createWebHashHistory, RouteRecordRaw } from 'vue-router'
import { api } from '@/api'
import { session } from '@/session'
import HomeView from '@/views/HomeView.vue'
import LoginView from '@/views/LoginView.vue'

const routes: Array<RouteRecordRaw> = [
  { path: '/login', name: 'login', component: LoginView, meta: { title: 'Sign in', public: true } },
  { path: '/', name: 'home', component: HomeView, meta: { title: 'Home' } },
  { path: '/routes', name: 'routes', component: () => import('@/views/RoutesView.vue'), meta: { title: 'Routes' } },
  { path: '/requests', name: 'requests', component: () => import('@/views/RequestsView.vue'), meta: { title: 'Requests' } },
  { path: '/connections', name: 'connections', component: () => import('@/views/ConnectionsView.vue'), meta: { title: 'Connections' } },
  { path: '/server', name: 'server', component: () => import('@/views/ServerView.vue'), meta: { title: 'Server' } },
  { path: '/java', name: 'java', component: () => import('@/views/JavaView.vue'), meta: { title: 'Java' } },
  { path: '/threads', name: 'threads', component: () => import('@/views/ThreadsView.vue'), meta: { title: 'Threads' } },
  { path: '/schedulers', name: 'schedulers', component: () => import('@/views/SchedulersView.vue'), meta: { title: 'Schedulers' } },
  { path: '/certificates', name: 'certificates', component: () => import('@/views/CertificatesView.vue'), meta: { title: 'Certificates' } },
  { path: '/terminal', name: 'terminal', component: () => import('@/views/LogFilesView.vue'), props: { kind: 'console' }, meta: { title: 'Terminal' } },
  { path: '/log-files', name: 'log-files', component: () => import('@/views/LogFilesView.vue'), props: { kind: 'requests' }, meta: { title: 'Log files' } },
  { path: '/settings', name: 'settings', component: () => import('@/views/SettingsView.vue'), meta: { title: 'Settings' } },
  { path: '/:pathMatch(.*)*', redirect: '/' }
]

const router = createRouter({
  // hash history: works from any path of the admin server with no server rule
  history: createWebHashHistory(),
  routes
})

router.beforeEach(async to => {
  if (!session.checked) {
    try {
      const info = await api.session()
      session.loginConfigured = info.login_configured
      if (info.authenticated) {
        session.signIn(info.username || '')
      }
    } catch (e) {
      // the login screen shows the problem
    }
    session.checked = true
  }
  if (!to.meta.public && !session.authenticated) {
    return { name: 'login', query: to.fullPath !== '/' ? { next: to.fullPath } : {} }
  }
  if (to.name === 'login' && session.authenticated) {
    return { name: 'home' }
  }
  return true
})

router.afterEach(to => {
  document.title = `${to.meta.title || 'Panel'} · Star`
})

session.onExpire(() => {
  const current = router.currentRoute.value
  if (current.name !== 'login') {
    router.replace({ name: 'login', query: { next: current.fullPath, expired: '1' } })
  }
})

export default router
