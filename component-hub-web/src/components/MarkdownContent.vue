<script setup lang="ts">
import { computed } from 'vue'
import { renderDocumentationMarkdown } from './documentationMarkdown'

const props = withDefaults(defineProps<{ source?: string; emptyText?: string }>(), {
  source: '', emptyText: '暂无说明',
})
const content = computed(() => renderDocumentationMarkdown(props.source.trim() || props.emptyText))
</script>

<template>
  <div class="markdown-content" v-html="content" />
</template>

<style scoped>
.markdown-content { min-width: 0; color: var(--text-main); font-size: var(--size-reading); line-height: var(--leading-reading); overflow-wrap: anywhere; }
.markdown-content :deep(> :first-child) { margin-top: 0; }
.markdown-content :deep(> :last-child) { margin-bottom: 0; }
.markdown-content :deep(p) { margin: 0 0 12px; white-space: normal; font-size: inherit; line-height: inherit; }
.markdown-content :deep(h1), .markdown-content :deep(h2), .markdown-content :deep(h3), .markdown-content :deep(h4), .markdown-content :deep(h5), .markdown-content :deep(h6) { margin: 20px 0 10px; color: var(--text-strong); font-weight: 600; line-height: 1.5; }
.markdown-content :deep(h1) { font-size: 22px; }
.markdown-content :deep(h2) { font-size: 20px; }
.markdown-content :deep(h3) { font-size: var(--size-section); }
.markdown-content :deep(h4), .markdown-content :deep(h5), .markdown-content :deep(h6) { font-size: var(--size-reading); }
.markdown-content :deep(ol), .markdown-content :deep(ul) { margin: 0 0 14px; padding-left: 26px; list-style-position: outside; }
.markdown-content :deep(ol) { list-style-type: decimal; }
.markdown-content :deep(ul) { list-style-type: disc; }
.markdown-content :deep(li) { display: list-item; padding-left: 4px; margin: 7px 0; }
.markdown-content :deep(li::marker) { color: var(--color-primary); font-weight: 600; }
.markdown-content :deep(li > p) { margin: 0; }
.markdown-content :deep(li > ol), .markdown-content :deep(li > ul) { margin: 6px 0; }
.markdown-content :deep(strong) { color: var(--text-strong); font-weight: 600; }
.markdown-content :deep(a) { color: var(--color-primary); text-decoration: underline; text-underline-offset: 3px; }
.markdown-content :deep(code) { padding: 2px 5px; border-radius: 4px; color: var(--text-main); background: var(--code-pill-bg); font-size: var(--size-caption); }
.markdown-content :deep(pre) { overflow-x: auto; margin: 12px 0; padding: 16px; border: 1px solid var(--code-border); border-radius: 8px; color: var(--code-text); background: var(--code-bg); line-height: 1.65; }
.markdown-content :deep(pre code) { padding: 0; color: inherit; background: transparent; white-space: pre; overflow-wrap: normal; }
.markdown-content :deep(blockquote) { margin: 12px 0; padding: 10px 14px; border-left: 3px solid var(--color-primary-border); color: var(--text-muted); background: var(--surface-blue); }
.markdown-content :deep(blockquote p:last-child) { margin-bottom: 0; }
.markdown-content :deep(table) { display: block; overflow-x: auto; max-width: 100%; margin: 12px 0; border-collapse: collapse; font-size: var(--size-body); line-height: var(--leading-table); }
.markdown-content :deep(th), .markdown-content :deep(td) { padding: 9px 12px; border: 1px solid var(--line); text-align: left; }
.markdown-content :deep(th) { font-size: var(--size-caption); background: var(--surface-subtle); font-weight: 600; }
.markdown-content :deep(hr) { margin: 20px 0; border: 0; border-top: 1px solid var(--line); }
.markdown-content :deep(img) { max-width: 100%; height: auto; }
</style>
