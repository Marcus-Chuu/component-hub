<script setup lang="ts">
import { IconCategory, IconHistory, IconList, IconStar } from '@tabler/icons-vue'

defineProps<{ categories: boolean; list: boolean; shelf?: 'favorites' | 'recent' }>()
defineEmits<{
  toggle: [panel: 'categories' | 'list']
  openShelf: [shelf: 'favorites' | 'recent']
}>()
const rails = [
  { key: 'categories', label: '分类栏', icon: IconCategory },
  { key: 'list', label: '列表栏', icon: IconList },
] as const
const shelves = [
  { key: 'favorites', label: '我的收藏', icon: IconStar },
  { key: 'recent', label: '最近浏览', icon: IconHistory },
] as const
</script>

<template>
  <div class="library-controls" role="group" aria-label="组件库快捷入口">
    <button v-for="rail in rails" :key="rail.key" type="button" :aria-controls="'library-' + rail.key"
      :aria-expanded="$props[rail.key]" :title="($props[rail.key] ? '收起' : '展开') + rail.label"
      :aria-label="($props[rail.key] ? '收起' : '展开') + rail.label" @click="$emit('toggle', rail.key)">
      <component :is="rail.icon" :size="16" />
    </button>
    <hr />
    <button v-for="entry in shelves" :key="entry.key" type="button" aria-controls="library-categories"
      :title="entry.label" :aria-label="entry.label" :aria-expanded="categories && shelf === entry.key"
      @click="$emit('openShelf', entry.key)">
      <component :is="entry.icon" :size="16" />
    </button>
  </div>
</template>

<style scoped>
.library-controls {
  grid-area: tools;
  position: sticky;
  top: calc(var(--nav-height) + 16px);
  display: grid;
  justify-items: center;
  gap: 4px;
  padding: 6px 0;
  border: 1px solid var(--line);
  border-radius: var(--radius-lg);
  background: var(--surface);
}
hr { width: 24px; margin: 3px 0; border: 0; border-top: 1px solid var(--line); }
button {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  padding: 0;
  border: 0;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-muted);
  cursor: pointer;
  transition: color 140ms, background-color 140ms;
}
button:is(:hover, :focus-visible, [aria-expanded=true]) {
  color: var(--color-primary);
  background: var(--color-primary-soft);
}
@media (max-width: 1024px) {
  .library-controls {
    position: fixed;
    top: clamp(calc(var(--nav-height) + 10px), 28dvh, 300px);
    left: 0;
    z-index: 11;
    max-height: calc(100dvh - var(--nav-height) - 20px);
    overflow-y: auto;
    border-left: none;
    border-radius: 0 10px 10px 0;
  }
  button { height: 44px; }
}
</style>
