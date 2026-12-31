<script setup lang="ts">
import { computed } from 'vue'

const props = defineProps<{ source: string }>()
// 在本地标记常用语法，全部使用文本节点。不渲染仓库提供的 HTML。
const tokens = computed(() => {
  const text = props.source || ''
  const plain = [{ value: text, kind: '' }]
  if (text.length > 48000) return plain
  const result: typeof plain = []
  const pattern = /(<!--[\s\S]*?-->|\/\/[^\n]*|\/\*[\s\S]*?\*\/)|("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')|(<\/?[\w.-]+)|([:@]?[\w.-]+(?==))|\b(import|from|export|default|const|function|return|new|let|async|await|true|false|null|undefined|type|interface)\b/g
  let cursor = 0
  for (const match of text.matchAll(pattern)) {
    if (result.length > 1600) return plain
    if (cursor !== match.index) result.push({ value: text.slice(cursor, match.index), kind: '' })
    result.push({ value: match[0], kind: match[1] ? 'comment' : match[2] ? 'string' : match[3] ? 'tag' : match[4] ? 'attr' : 'keyword' })
    cursor = match.index + match[0].length
  }
  result.push({ value: text.slice(cursor), kind: '' })
  return result
})
</script>

<template>
  <code class="source-text"><span v-for="(token, i) in tokens" :key="i" :class="token.kind">{{ token.value }}</span></code>
</template>

<style scoped>
.source-text { font: 14px/1.8 var(--font-mono); tab-size: 2; color: var(--code-text); }
.source-text .comment { color: var(--code-comment); }
.source-text .tag { color: var(--code-tag); }
.source-text .attr { color: var(--code-attr); }
.source-text .string { color: var(--code-string); }
.source-text .keyword { color: var(--code-keyword); }
</style>
