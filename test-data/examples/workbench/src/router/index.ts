import { createRouter, createWebHashHistory } from 'vue-router'
import DashboardView from '@/views/DashboardView.vue'
import UserManagementView from '@/views/UserManagementView.vue'
import ComponentExamplesView from '@/views/ComponentExamplesView.vue'

export default createRouter({
  history: createWebHashHistory(),
  routes: [
    { path: '/', component: DashboardView },
    { path: '/users', component: UserManagementView },
    { path: '/examples', component: ComponentExamplesView },
  ],
})
