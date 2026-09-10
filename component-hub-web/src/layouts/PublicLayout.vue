<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { IconBell, IconBox, IconChevronDown, IconLogout, IconUser } from '@tabler/icons-vue'
import { useRoute, useRouter } from 'vue-router'
import AuthDialog from '../components/AuthDialog.vue'
import { useUserStore } from '../stores/user'

const route = useRoute()
const router = useRouter()
const user = useUserStore()
const authOpen = ref(route.query.auth === 'login')
const accountOpen = ref(false)
const noticeOpen = ref(false)

const navItems = computed(() => {
  const items = [
    { label: '首页', to: '/', match: 'home' },
    { label: '使用指南', to: '/guide', match: 'guide' },
    { label: '组件文档', to: '/components', match: 'components' },
  ]
  if (user.canManage) items.push({ label: '后台管理', to: '/admin/components/create', match: 'admin' })
  return items
})

watch(() => route.query.auth, (value) => { if (value === 'login') authOpen.value = true })
async function loginSuccess() {
  authOpen.value = false
  const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : ''
  await router.replace(redirect || (user.canManage ? '/admin/components/create' : '/'))
}
function logout() { user.logout(); accountOpen.value = false; router.push('/') }
function unauthorized() { user.logout(); authOpen.value = true }
function closeMenus() { accountOpen.value = false; noticeOpen.value = false }
onMounted(() => {
  window.addEventListener('component-hub:unauthorized', unauthorized)
  document.addEventListener('click', closeMenus)
})
onBeforeUnmount(() => {
  window.removeEventListener('component-hub:unauthorized', unauthorized)
  document.removeEventListener('click', closeMenus)
})
</script>

<template>
  <div class="app-shell">
    <header class="top-nav">
      <RouterLink class="brand" to="/" aria-label="组件中心首页">
        <span class="brand-mark"><IconBox :size="21" :stroke-width="1.9" /></span>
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
      <div v-if="user.authenticated" class="account-area">
        <div class="notice-wrap">
          <button class="notice-button" type="button" aria-label="通知" :aria-expanded="noticeOpen" @click.stop="noticeOpen = !noticeOpen"><IconBell :size="18" /></button>
          <div v-if="noticeOpen" class="notice-menu" @click.stop>
            <b>通知</b>
            <p class="notice-empty">暂无通知</p>
          </div>
        </div>
        <button class="account-button" type="button" @click.stop="accountOpen = !accountOpen"><span><IconUser :size="16" /></span>{{ user.profile?.name }}<IconChevronDown :size="15" /></button>
        <div v-if="accountOpen" class="account-menu"><b>{{ user.profile?.name }}</b><small>{{ user.profile?.departmentName }}</small><button type="button" @click="logout"><IconLogout :size="16" />退出登录</button></div>
      </div>
      <button v-else class="login-button" type="button" @click="authOpen = true"><IconUser :size="17" />登录</button>
    </header>
    <main>
      <RouterView />
    </main>
    <AuthDialog v-if="authOpen" @close="authOpen = false" @success="loginSuccess" />
  </div>
</template>
