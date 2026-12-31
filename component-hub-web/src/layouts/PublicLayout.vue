<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { IconBox, IconChevronDown, IconKey, IconLogout, IconMenu2, IconSearch, IconSun, IconMoon, IconX } from '@tabler/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import ComponentFinder from '../components/ComponentFinder.vue'
import { dark, toggleTheme } from '../stores/theme'
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const finder = ref<InstanceType<typeof ComponentFinder>>()
const shortcut = /Mac|iPhone|iPad/.test(navigator.platform) ? '⌘ K' : 'Ctrl K'
const accountOpen = ref(false)
const mobileNavOpen = ref(false)
const navItems = computed(() => {
  const items = [
    { label: '组件库', to: '/components', match: 'components' },
    { label: '概览', to: '/overview', match: 'home' },
    { label: '使用指南', to: '/guide', match: 'guide' },
  ]
  if (user.canManage) items.push({ label: '后台管理', to: '/admin/components', match: 'admin' })
  return items
})

const userInitial = computed(() => (user.profile?.name || '用').trim().slice(0, 1))

watch(() => route.fullPath, () => { mobileNavOpen.value = false; accountOpen.value = false })

function openFinder() {
  accountOpen.value = false
  mobileNavOpen.value = false
  finder.value?.open()
}

function logout() { void router.replace('/logout') }
function unauthorized() {
  user.logout(true)
  void router.replace({ name: 'login', query: { redirect: route.fullPath } })
}
function passwordRequired() {
  if (user.profile) user.profile.passwordChangeRequired = true
  void router.replace('/account/password')
}
function closeMenus() { accountOpen.value = false }
function onKeydown(event: KeyboardEvent) {
  if (!event.isComposing && (event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    openFinder()
  }
}

onMounted(() => {
  window.addEventListener('component-hub:unauthorized', unauthorized)
  window.addEventListener('component-hub:password-required', passwordRequired)
  window.addEventListener('keydown', onKeydown)
  document.addEventListener('click', closeMenus)
})
onBeforeUnmount(() => {
  window.removeEventListener('component-hub:unauthorized', unauthorized)
  window.removeEventListener('component-hub:password-required', passwordRequired)
  window.removeEventListener('keydown', onKeydown)
  document.removeEventListener('click', closeMenus)
})
</script>

<template>
  <div class="app-shell">
    <header class="top-nav">
      <div class="top-nav-left">
        <button
          class="mobile-nav-trigger"
          type="button"
          aria-label="打开导航菜单"
          :aria-expanded="mobileNavOpen"
          @click="mobileNavOpen = !mobileNavOpen"
        >
          <IconX v-if="mobileNavOpen" :size="20" />
          <IconMenu2 v-else :size="20" />
        </button>
        <RouterLink class="brand" to="/" aria-label="组件中心首页">
          <span class="brand-mark"><IconBox :size="18" :stroke-width="2" /></span>
          <span>组件中心</span>
        </RouterLink>
        <nav class="main-nav" aria-label="主导航">
          <RouterLink
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            :class="{ active: item.match === 'admin' ? String(route.name).startsWith('admin') : route.name === item.match }"
          >
            {{ item.label }}
          </RouterLink>
        </nav>
      </div>

      <div class="top-nav-right">
        <button type="button" class="topbar-search finder-trigger" aria-haspopup="dialog" aria-label="全局搜索组件" @click="openFinder">
          <IconSearch :size="16" /><span>查找组件</span><kbd class="topbar-kbd">{{ shortcut }}</kbd>
        </button>
        <ComponentFinder ref="finder" :user-id="user.profile?.id" />

        <button type="button" class="theme-toggle" :aria-label="dark ? '切换浅色模式' : '切换深色模式'" @click="toggleTheme">
          <IconSun v-if="dark" :size="18" /><IconMoon v-else :size="18" />
        </button>
        <div class="account-area">
          <button class="account-button" type="button" :aria-expanded="accountOpen" @click.stop="accountOpen = !accountOpen">
            <span class="account-avatar">{{ userInitial }}</span>
            <span class="account-name">{{ user.profile?.name }}</span>
            <IconChevronDown :size="14" />
          </button>
          <div v-if="accountOpen" class="account-menu" @click.stop>
            <div class="account-menu-head">
              <b>{{ user.profile?.name }}</b>
              <small>{{ user.profile?.departmentName || '企业研发团队' }}</small>
            </div>
            <RouterLink to="/account/password" @click="accountOpen = false">
              <IconKey :size="15" />修改密码
            </RouterLink>
            <button type="button" @click="logout">
              <IconLogout :size="15" />退出登录
            </button>
          </div>
        </div>
      </div>
    </header>

    <nav v-if="mobileNavOpen" class="mobile-nav-drawer" aria-label="移动端导航">
      <RouterLink
        v-for="item in navItems"
        :key="item.to"
        :to="item.to"
        :class="{ active: item.match === 'admin' ? String(route.name).startsWith('admin') : route.name === item.match }"
      >
        {{ item.label }}
      </RouterLink>
    </nav>

    <main>
      <RouterView />
    </main>
  </div>
</template>

<style scoped>
.finder-trigger { cursor: pointer; font-size: 14px; white-space: nowrap; }
.finder-trigger span { margin-right: auto; }
.finder-trigger:hover { color: var(--color-primary); border-color: var(--color-primary-border); }
@media (max-width: 768px) {
  .top-nav .finder-trigger { display: inline-flex; width: 34px; justify-content: center; padding: 0; }
  .finder-trigger span, .finder-trigger kbd { display: none; }
}
</style>
