import { createRouter, createWebHistory } from 'vue-router'
import LoginView from '../views/status/LoginView.vue'
import PublicLayout from '../layouts/PublicLayout.vue'
import { useUserStore } from '../stores/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/logout', name: 'logout', component: LoginView },
    { path: '/login', name: 'login', component: LoginView },
    {
      path: '/',
      component: PublicLayout,
      children: [
        { path: '', redirect: '/components' },
        { path: 'overview', name: 'home', component: () => import('../views/home/HomeView.vue') },
        { path: 'guide', name: 'guide', component: () => import('../views/guide/GuideView.vue') },
        { path: 'components/:code?', name: 'components', component: () => import('../views/component-docs/ComponentDocsView.vue') },
        { path: '403', name: 'forbidden', component: () => import('../views/status/ForbiddenView.vue') },
        { path: 'account/password', name: 'change-password', component: () => import('../views/status/ChangePasswordView.vue'), meta: { requiresAuth: true } },
        {
          path: 'admin',
          component: () => import('../layouts/AdminLayout.vue'),
          meta: { requiresManager: true },
          children: [
            { path: '', redirect: '/admin/components' },
            { path: 'components', name: 'admin-components', component: () => import('../views/admin/ComponentListView.vue') },
            { path: 'components/create', name: 'admin-component-create', component: () => import('../views/admin/ComponentEditorView.vue') },
            { path: 'components/:id/edit', name: 'admin-component-edit', component: () => import('../views/admin/ComponentEditorView.vue') },
            { path: 'components/:id/preview', name: 'admin-component-preview', component: () => import('../views/admin/DraftPreviewView.vue') },
            { path: 'components/ai-import', name: 'admin-ai-import', component: () => import('../views/admin/AiImportView.vue') },
            { path: 'categories', name: 'admin-categories', component: () => import('../views/admin/CategoryManagementView.vue') },
            { path: 'system-repositories', name: 'admin-repositories', component: () => import('../views/admin/RepositoryManagementView.vue') },
            { path: 'auto-scan', name: 'admin-auto-scan', component: () => import('../views/admin/AutoScanView.vue') },
            { path: 'preview-settings', name: 'admin-preview-settings', component: () => import('../views/admin/PreviewSettingsView.vue'), meta: { requiresAdmin: true } },
            { path: 'users', name: 'admin-users', component: () => import('../views/admin/UserManagementView.vue'), meta: { requiresAdmin: true } },
            { path: 'options', name: 'admin-options', component: () => import('../views/admin/OptionManagementView.vue'), meta: { requiresAdmin: true } },
          ],
        },
      ],
    },
  ],
  scrollBehavior: (to, from) => {
    if (to.name === 'admin-ai-import' && to.name === from.name) return false
    return { top: 0 }
  },
})

router.beforeEach(async (to) => {
  const user = useUserStore()
  // 此时编辑器的离开确认已通过，取消导航不会提前清空登录信息。
  if (to.name === 'logout') {
    user.logout()
    return '/login'
  }
  if (to.name === 'login') {
    if (!user.restoreError) await user.restore()
    return user.authenticated ? '/components' : true
  }
  await user.restore()
  if (!user.authenticated) return { name: 'login', query: to.fullPath === '/components' ? {} : { redirect: to.fullPath } }
  if (user.profile?.passwordChangeRequired && to.name !== 'change-password') return '/account/password'
  if (to.meta.requiresManager && !user.canManage) return '/403'
  if (to.meta.requiresAdmin && !user.isAdmin) return '/403'
  return true
})

export default router
