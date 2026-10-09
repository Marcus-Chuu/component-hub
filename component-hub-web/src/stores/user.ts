import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { authApi, type UserProfile } from '../api/auth'
import { TOKEN_STORAGE_KEY, PROFILE_STORAGE_KEY } from '../api/http'

export const useUserStore = defineStore('user', () => {
  const profile = ref<UserProfile | null>(JSON.parse(localStorage.getItem(PROFILE_STORAGE_KEY) || 'null'))
  const token = ref(localStorage.getItem(TOKEN_STORAGE_KEY) || '')
  const authenticated = computed(() => Boolean(token.value && profile.value))
  const canManage = computed(() => profile.value?.roles.some((role) => role === 'ADMIN' || role === 'MAINTAINER') ?? false)
  const isAdmin = computed(() => profile.value?.roles.includes('ADMIN') ?? false)

  async function login(employeeNo: string, password: string) {
    const result = await authApi.login(employeeNo, password)
    token.value = result.accessToken; profile.value = result.profile
    localStorage.setItem(TOKEN_STORAGE_KEY, token.value)
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify(profile.value))
  }
  function logout() { token.value = ''; profile.value = null; localStorage.removeItem(TOKEN_STORAGE_KEY); localStorage.removeItem(PROFILE_STORAGE_KEY) }
  return { profile, token, authenticated, canManage, isAdmin, login, logout }
})
