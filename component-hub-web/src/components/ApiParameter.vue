<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ value?: string | null }>()

/** 只拆分签名末尾的中文注释。函数类型、对象和引号内的括号原样展示。 */
const parts = computed(() => {
  const text = props.value?.trim()
  if (!text || text === '无' || text === '—') return null

  const match = /^([\w$.,:<>\[\]|?& \t-]+)(?:（([^（）]+)）|\(([^()]+)\))$/u.exec(text)
  if (match) {
    const [, prefix = '', fullWidthNote, note = fullWidthNote] = match
    if (note && /\p{Script=Han}/u.test(note) && (fullWidthNote || prefix.endsWith(' '))) {
      return { signature: prefix.trim(), note }
    }
  }
  if (/^\p{Script=Han}/u.test(text)) return { note: text }
  return { signature: text }
})
</script>

<template>
  <template v-if="parts">
    <code v-if="parts.signature" class="api-signature">{{ parts.signature }}</code>
    <span v-if="parts.note" class="api-parameter-note">{{ parts.note }}</span>
  </template>
  <template v-else>—</template>
</template>
