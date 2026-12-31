import { computed, ref, watch } from 'vue'
import { defineStore } from 'pinia'

/** 记住桌面侧栏的展开状态。窄屏独立使用抽屉，不修改桌面偏好。 */
export const useLibraryPanels = defineStore('libraryPanels', () => {
  const key = 'component-hub-library-panels'
  const saved = localStorage.getItem(key)
  const categories = ref(saved !== 'list' && saved !== 'detail')
  const list = ref(saved !== 'categories' && saved !== 'detail')
  const detailOnly = computed(() => !categories.value && !list.value)
  const layout = computed(() => categories.value ? (list.value ? 'both' : 'categories') : (list.value ? 'list' : 'detail'))
  watch(layout, value => localStorage.setItem(key, value))

  function toggleBoth() {
    const expand = detailOnly.value
    categories.value = expand
    list.value = expand
  }

  return { categories, list, detailOnly, layout, toggleBoth }
})
