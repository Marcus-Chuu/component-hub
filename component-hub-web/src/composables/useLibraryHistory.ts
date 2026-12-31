import { ref, watch } from 'vue'
import type { ComponentSummary } from '../api/catalog'

export type LibraryEntry = Pick<ComponentSummary, 'code' | 'name'>

/** 搜索框每次打开时读取最新记录，不为每次打开注册监听。 */
export function readLibraryEntries(userId: number | undefined, group: 'recent' | 'favorites'): LibraryEntry[] {
  if (!userId) return []
  try {
    const data = JSON.parse(localStorage.getItem('component-hub:' + userId + ':' + group) || '[]')
    if (Array.isArray(data)) return data.filter(item => typeof item?.code === 'string' && typeof item.name === 'string')
  } catch { /* 浏览器禁用本地存储时仍可搜索。 */ }
  return []
}

/** 只保存组件入口，不缓存源码。每次打开都重新检查组件是否仍然可读。 */
export function useLibraryHistory(userId?: number) {
  function entries(group: 'recent' | 'favorites') {
    const key = `component-hub:${userId}:${group}`
    const items = ref(readLibraryEntries(userId, group))
    if (!userId) return items
    watch(items, value => {
      try { localStorage.setItem(key, JSON.stringify(value)) } catch { /* 存储不可用时仍支持本次浏览 */ }
    })
    return items
  }

  const favorites = entries('favorites')
  const recent = entries('recent')
  function visit({ name, code }: LibraryEntry) {
    recent.value = [{ name, code }, ...recent.value.filter(item => item.code !== code)].slice(0, 20)
    if (favorites.value.some(item => item.code === code && item.name !== name)) {
      favorites.value = favorites.value.map(item => item.code === code ? { name, code } : item)
    }
  }
  function toggleFavorite({ name, code }: LibraryEntry) {
    const rest = favorites.value.filter(item => item.code !== code)
    favorites.value = rest.length === favorites.value.length ? [{ name, code }, ...rest] : rest
  }
  return { favorites, recent, visit, toggleFavorite }
}
