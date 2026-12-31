import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { authApi, type UserProfile } from '../api/auth'
import { useComponentDraftStore } from './componentDraft'
import { authToken, TOKEN_STORAGE_KEY, PROFILE_STORAGE_KEY } from '../api/http'

export const useUserStore = defineStore('user', () => {
  const token = ref(authToken())
  const profile = ref<UserProfile | null>(null)
  const notice = ref('')
  const restoreError = ref('')
  let verifiedToken = ''
  let restoring: Promise<void> | undefined
  // 缓存仅作为显示数据，首次路由放行前必须用服务器返回的资料核对权限。
  if (token.value) {
    try {
      const cached = JSON.parse(localStorage.getItem(PROFILE_STORAGE_KEY) || 'null')
      if (Array.isArray(cached?.roles)) profile.value = cached
    } catch { localStorage.removeItem(PROFILE_STORAGE_KEY) }
  }
  const authenticated = computed(() => Boolean(token.value && profile.value))
  const canManage = computed(() => profile.value?.roles.some((role) => role === 'ADMIN' || role === 'MAINTAINER') ?? false)
  const isAdmin = computed(() => profile.value?.roles.includes('ADMIN') ?? false)

  function acceptSession(value: string, data: UserProfile) {
    if (!value || !data?.id || !Array.isArray(data.roles)) throw new Error('登录信息不完整')
    token.value = verifiedToken = value
    profile.value = data
    notice.value = restoreError.value = ''
    localStorage.setItem(TOKEN_STORAGE_KEY, value)
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify(data))
  }

  async function login(employeeNo: string, password: string) {
    const result = await authApi.login(employeeNo, password)
    acceptSession(result.accessToken, result.profile)
  }

  function logout(expired = false) {
    token.value = verifiedToken = ''
    profile.value = null
    restoreError.value = ''
    notice.value = expired ? '登录已失效，请重新登录' : ''
    localStorage.removeItem(TOKEN_STORAGE_KEY)
    localStorage.removeItem(PROFILE_STORAGE_KEY)
    useComponentDraftStore().clearAiDraft()
  }

  /** 刷新只校验一次。暂时无法访问服务时保留凭证，允许用户重试。 */
  async function restore() {
    const value = token.value
    if (!value || verifiedToken === value) return
    if (!restoring) {
      restoring = authApi.profile().then(data => {
        if (value === token.value && value === authToken()) acceptSession(value, data)
      }).catch(() => {
        if (value !== token.value) return
        if (!authToken()) logout(true)
        else {
          profile.value = null
          restoreError.value = '暂时无法恢复登录状态，请检查网络或服务后重试'
        }
      }).finally(() => { restoring = undefined })
    }
    await restoring
  }

  return { profile, token, authenticated, canManage, isAdmin, login, logout, restore, restoreError, notice }
})
