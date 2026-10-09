<script setup lang="ts">
import { IconBox, IconCategory, IconClockBolt, IconFileDescription, IconGitBranch, IconSparkles } from '@tabler/icons-vue'

const groups = [
  { title: '组件维护', items: [{ label: '组件录入', to: '/admin/components/create', icon: IconFileDescription }, { label: 'AI 组件解析', to: '/admin/components/ai-import', icon: IconSparkles }] },
  { title: '分类管理', items: [{ label: '分类管理', to: '/admin/categories', icon: IconCategory }] },
  { title: '系统配置', items: [{ label: '系统仓库配置', to: '/admin/system-repositories', icon: IconGitBranch }, { label: '自动扫描', to: '/admin/auto-scan', icon: IconClockBolt }] },
]
</script>

<template>
  <div class="admin-shell">
    <aside class="admin-sidebar">
      <div v-for="group in groups" :key="group.title" class="admin-nav-group">
        <h2>{{ group.title }}</h2>
        <RouterLink v-for="item in group.items" :key="item.to" :to="item.to" :class="{ active: $route.path === item.to || (item.to === '/admin/components/create' && $route.path.includes('/admin/components/') && !$route.path.includes('ai-import')) }">
          <component :is="item.icon" :size="17" /><span>{{ item.label }}</span>
        </RouterLink>
      </div>
      <div class="sidebar-foot"><IconBox :size="17" /><span>Component Hub MVP</span></div>
    </aside>
    <main class="admin-main"><RouterView /></main>
  </div>
</template>
