<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { IconArrowRight, IconHistory, IconSearch, IconStar, IconX } from '@tabler/icons-vue'
import { catalogApi } from '../api/catalog'
import { readLibraryEntries, type LibraryEntry } from '../composables/useLibraryHistory'

type Result = LibraryEntry & { systemName?: string; source?: 'recent' | 'favorites' }
const props = defineProps<{ userId?: number }>()
const router = useRouter()
const dialog = ref<HTMLDialogElement>()
const input = ref<HTMLInputElement>()
const query = ref('')
const keyword = computed(() => query.value.trim())
const personal = shallowRef<Result[]>([])
const matches = shallowRef<Result[]>([])
const rows = computed(() => keyword.value ? matches.value : personal.value)
const selected = ref(-1)
const state = ref<'ready' | 'waiting' | 'failed'>('ready')
const visible = ref(false)
const retry = ref(0)

function open() {
  const saved = readLibraryEntries(props.userId, 'favorites').slice(0, 4)
  const recent = readLibraryEntries(props.userId, 'recent').filter(item => !saved.some(f => f.code === item.code))
  personal.value = [
    ...saved.map(item => ({ ...item, source: 'favorites' as const })),
    ...recent.slice(0, 8 - saved.length).map(item => ({ ...item, source: 'recent' as const })),
  ]
  if (!dialog.value?.open) dialog.value?.showModal()
  visible.value = true
  input.value?.focus()
  input.value?.select()
}
defineExpose({ open })

function close() {
  visible.value = false
  dialog.value?.close()
  query.value = ''
}
onBeforeUnmount(close)

// 中文输入法合成期间 v-model 保持原值。关键词变化立即撤销旧请求，仅提交稳定的输入。
watch([keyword, visible, retry], ([text, showing], _, cleanup) => {
  matches.value = []
  selected.value = -1
  state.value = 'ready'
  if (!showing || !text) return
  state.value = 'waiting'
  const request = new AbortController()
  const timer = window.setTimeout(async () => {
    try {
      const result = await catalogApi.components({ keyword: text, pageNo: 1, pageSize: 8 }, request.signal)
      if (request.signal.aborted) return
      matches.value = result.records.slice(0, 8)
      state.value = 'ready'
    } catch {
      if (!request.signal.aborted) state.value = 'failed'
    }
  }, 200)
  cleanup(() => { clearTimeout(timer); request.abort() })
}, { flush: 'sync' })

/** 中文输入法选词也使用方向键和回车，合成结束前交给浏览器处理。 */
function handleKey(event: KeyboardEvent) {
  if (event.isComposing || event.keyCode === 229) return
  if (!['Enter', 'ArrowUp', 'ArrowDown'].includes(event.key)) return
  event.preventDefault()
  if (event.key === 'Enter') navigate(rows.value[selected.value])
  else move(event.key === 'ArrowDown' ? 1 : -1)
}

function move(step: number) {
  const size = rows.value.length
  if (!size) return
  selected.value = selected.value < 0 ? (step < 0 ? size - 1 : 0) : (selected.value + size + step) % size
  void nextTick(() => document.getElementById('find-' + selected.value)?.scrollIntoView({ block: 'nearest' }))
}

function navigate(item?: Result) {
  const query = keyword.value ? { keyword: keyword.value, scope: 'all' } : {}
  close()
  void router.push({ name: 'components', params: { code: item?.code || '' }, query })
}
</script>

<template>
  <dialog ref="dialog" class="finder" aria-label="查找组件" @cancel.prevent="close" @click.self="close">
    <div class="finder-inner">
      <div class="finder-field">
        <IconSearch :size="21" />
        <input ref="input" v-model="query" type="text" autocomplete="off" role="combobox"
          aria-label="搜索全部部门的组件" aria-controls="find-results" :aria-expanded="visible" aria-autocomplete="list"
          :aria-activedescendant="selected >= 0 ? 'find-' + selected : undefined"
          placeholder="输入名称、英文编码或标签" maxlength="100"
          @keydown="handleKey" />
        <button aria-label="关闭搜索" @click="close"><IconX :size="18" /></button>
      </div>
      <div class="finder-results">
        <p role="status">{{ state === 'waiting' ? '正在搜索…' : state === 'failed' ? '搜索暂时不可用' :
          keyword ? (rows.length ? '全部部门 · 匹配组件' : '没有匹配的组件，试试更短的关键词') :
          rows.length ? '收藏与最近浏览' : '搜索全部部门的已发布组件' }}</p>
        <button v-if="state === 'failed'" class="finder-more" @click="retry++">重新搜索</button>
        <div id="find-results" role="listbox" aria-label="组件结果">
          <button v-for="(item, i) in rows" :id="'find-' + i" :key="item.code" role="option"
            :aria-selected="selected === i" tabindex="-1" @click="navigate(item)">
            <IconStar v-if="item.source === 'favorites'" :size="17" />
            <IconHistory v-else-if="item.source" :size="17" />
            <IconArrowRight v-else :size="17" />
            <b>{{ item.name }}</b><code>{{ item.code }}</code><small>{{ item.systemName }}</small>
          </button>
        </div>
        <button class="finder-more" @click="navigate()">{{ keyword ? '查看全部搜索结果' : '浏览组件库' }}<IconArrowRight :size="15" /></button>
      </div>
      <footer><span>↑ ↓ 选择</span><span>Enter 打开</span><span>Esc 关闭</span></footer>
    </div>
  </dialog>
</template>

<style scoped>
.finder { position: fixed; inset: 12dvh auto auto 50%; transform: translateX(-50%); width: min(590px,94vw); max-height: 80dvh; margin: 0; border: 1px solid var(--line); border-radius: 16px; padding: 0; background: var(--surface); color: var(--text-main); box-shadow: 0 24px 80px #0f19363b; }
.finder::backdrop { background: #101b355c; backdrop-filter: blur(3px); }
.finder-inner { display: flex; flex-direction: column; max-height: 79dvh; }
.finder-field, footer, button { display: flex; align-items: center; gap: 12px; }
.finder-field { padding: 15px 19px; color: var(--color-primary); border-bottom: 1px solid var(--line); }
input { flex: 1; min-width: 0; border: none; background: none; font-size: 17px; color: var(--text-main); outline: none; }
button { padding: 7px; color: var(--text-muted); background: none; border: 0; border-radius: 7px; cursor: pointer; }
.finder-results { padding: 10px; overflow: auto; overscroll-behavior: contain; }
p, small, code, footer { font-size: 13px; color: var(--text-subtle); }
p { padding: 6px 10px 10px; }
.finder-results button { padding: 11px; width: 100%; text-align: left; }
button:hover, button[aria-selected=true] { background: var(--color-primary-soft); color: var(--color-primary); }
b, code, small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
b { color: var(--text-main); font-size: 15px; }
small { margin-left: auto; }
.finder-more { color: var(--color-primary); }
footer { background: var(--surface-subtle); border-top: 1px solid var(--line); padding: 10px 20px; justify-content: end; }
@media (max-width:600px) { small, footer { display:none; } .finder { top:5dvh; } }
</style>
