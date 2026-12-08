import { onBeforeUnmount, ref } from 'vue'
import { listUsers } from '@/api/users'
import { demoUsers } from '@/mocks/users'
import type { UserQuery } from '@/types/user'

export function useUserDirectory() {
  const rows = ref(demoUsers.map((user) => ({ ...user })))
  const loading = ref(false)
  const error = ref('')
  let requestId = 0
  onBeforeUnmount(() => { requestId += 1 })

  async function reload(query: UserQuery) {
    const current = ++requestId
    loading.value = true
    error.value = ''
    try {
      const result = await listUsers(query)
      if (current === requestId) rows.value = result
    } catch (cause) {
      if (current === requestId) error.value = cause instanceof Error ? cause.message : '加载失败'
    } finally {
      if (current === requestId) loading.value = false
    }
  }
  return { rows, loading, error, reload }
}
