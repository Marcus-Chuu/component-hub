<script setup lang="ts">
import { computed, ref } from 'vue'
import {
  IconAdjustments,
  IconBox,
  IconCategory,
  IconClockBolt,
  IconFileDescription,
  IconGitBranch,
  IconDeviceDesktop,
  IconLayoutList,
  IconMenu2,
  IconSparkles,
  IconUsers,
  IconX,
} from '@tabler/icons-vue'
import { useUserStore } from '../stores/user'

const user = useUserStore()
const mobileSidebarOpen = ref(false)

const groups = computed(() => [
  {
    title: '组件维护',
    items: [
      { label: '组件管理', to: '/admin/components', icon: IconLayoutList },
      { label: '组件录入', to: '/admin/components/create', icon: IconFileDescription },
      { label: 'AI 组件解析', to: '/admin/components/ai-import', icon: IconSparkles },
    ],
  },
  {
    title: '分类管理',
    items: [{ label: '分类管理', to: '/admin/categories', icon: IconCategory }],
  },
  {
    title: '系统配置',
    items: [
      { label: '系统仓库配置', to: '/admin/system-repositories', icon: IconGitBranch },
      { label: '自动扫描', to: '/admin/auto-scan', icon: IconClockBolt },
      ...(user.isAdmin
        ? [
            { label: '预览设置', to: '/admin/preview-settings', icon: IconDeviceDesktop },
            { label: '用户管理', to: '/admin/users', icon: IconUsers },
            { label: '基础选项管理', to: '/admin/options', icon: IconAdjustments },
          ]
        : []),
    ],
  },
])

function isActive(to: string, path: string) {
  if (to === '/admin/components') {
    return path === '/admin/components' || /\/admin\/components\/\d+\/(edit|preview)/.test(path)
  }
  return path === to
}
</script>

<template>
  <div class="admin-shell">
    <div class="admin-mobile-bar">
      <button type="button" class="admin-sidebar-toggle" @click="mobileSidebarOpen = !mobileSidebarOpen">
        <IconX v-if="mobileSidebarOpen" :size="18" />
        <IconMenu2 v-else :size="18" />
        <span>管理菜单</span>
      </button>
    </div>

    <aside class="admin-sidebar" :class="{ open: mobileSidebarOpen }">
      <div v-for="group in groups" :key="group.title" class="admin-nav-group">
        <h2>{{ group.title }}</h2>
        <RouterLink
          v-for="item in group.items"
          :key="item.to"
          :to="item.to"
          :class="{ active: isActive(item.to, $route.path) }"
          @click="mobileSidebarOpen = false"
        >
          <component :is="item.icon" :size="17" />
          <span>{{ item.label }}</span>
        </RouterLink>
      </div>
      <div class="sidebar-foot">
        <IconBox :size="16" />
        <span>企业组件资产平台</span>
      </div>
    </aside>

    <div v-if="mobileSidebarOpen" class="admin-sidebar-backdrop" @click="mobileSidebarOpen = false" />

    <main class="admin-main"><RouterView /></main>
  </div>
</template>
