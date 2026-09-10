import { ref } from 'vue'
import { defineStore } from 'pinia'
import type { AiDraft } from '../api/ai'

export const useComponentDraftStore = defineStore('componentDraft', () => {
  const aiDraft = ref<AiDraft | null>(null)
  const aiSystemId = ref<number | undefined>()
  const dirty = ref(false)
  function useAiDraft(value: AiDraft, systemId?: number) { aiDraft.value = value; aiSystemId.value = systemId; dirty.value = true }
  function clearAiDraft() { aiDraft.value = null; aiSystemId.value = undefined; dirty.value = false }
  return { aiDraft, aiSystemId, dirty, useAiDraft, clearAiDraft }
})
