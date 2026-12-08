import { createRouter, createWebHistory } from 'vue-router'
import PublicLayout from '../layouts/PublicLayout.vue'
import HomeView from '../views/home/HomeView.vue'
import GuideView from '../views/guide/GuideView.vue'
import ComponentDocsView from '../views/component-docs/ComponentDocsView.vue'
import AdminLayout from '../layouts/AdminLayout.vue'
import ComponentEditorView from '../views/admin/ComponentEditorView.vue'
import AiImportView from '../views/admin/AiImportView.vue'
import CategoryManagementView from '../views/admin/CategoryManagementView.vue'
import RepositoryManagementView from '../views/admin/RepositoryManagementView.vue'
import DraftPreviewView from '../views/admin/DraftPreviewView.vue'
import AutoScanView from '../views/admin/AutoScanView.vue'
import UserManagementView from '../views/admin/UserManagementView.vue'
import OptionManagementView from '../views/admin/OptionManagementView.vue'
import ForbiddenView from '../views/status/ForbiddenView.vue'
import { useUserStore } from '../stores/user'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    {
      path: '/',
      component: PublicLayout,
      children: [
        { path: '', name: 'home', component: HomeView },
        { path: 'guide', name: 'guide', component: GuideView },
        { path: 'components/:code?', name: 'components', component: ComponentDocsView },
        { path: '403', name: 'forbidden', component: ForbiddenView },
        {
          path: 'admin', component: AdminLayout, meta: { requiresManager: true }, children: [
            { path: 'components/create', name: 'admin-component-create', component: ComponentEditorView },
            { path: 'components/:id/edit', name: 'admin-component-edit', component: ComponentEditorView },
            { path: 'components/:id/preview', name: 'admin-component-preview', component: DraftPreviewView },
            { path: 'components/ai-import', name: 'admin-ai-import', component: AiImportView },
            { path: 'categories', name: 'admin-categories', component: CategoryManagementView },
            { path: 'system-repositories', name: 'admin-repositories', component: RepositoryManagementView },
            { path: 'auto-scan', name: 'admin-auto-scan', component: AutoScanView },
            { path: 'users', name: 'admin-users', component: UserManagementView, meta: { requiresAdmin: true } },
            { path: 'options', name: 'admin-options', component: OptionManagementView, meta: { requiresAdmin: true } },
          ],
        },
      ],
    },
  ],
  scrollBehavior: () => ({ top: 0 }),
})

router.beforeEach((to) => {
  if (!to.matched.some((record) => record.meta.requiresManager)) return true
  const user = useUserStore()
  if (!user.authenticated) return { path: '/', query: { auth: 'login', redirect: to.fullPath } }
  if (!user.canManage) return '/403'
  if (to.matched.some((record) => record.meta.requiresAdmin) && !user.isAdmin) return '/403'
  return true
})

export default router
