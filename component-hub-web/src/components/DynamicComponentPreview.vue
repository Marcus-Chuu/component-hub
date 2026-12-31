<script setup lang="ts">
import SourceText from './SourceText.vue'
import { reactPreviewFrame } from './reactPreviewFrame'
import { ElInput, ElInputNumber, ElMessage, ElOption, ElSelect, ElSwitch } from 'element-plus'
import { copyText } from '../utils/clipboard'
import { computed, nextTick, onBeforeMount, onBeforeUnmount, onMounted, ref, toRaw, watch } from 'vue'
import {
  IconCode,
  IconCopy,
  IconAdjustmentsHorizontal,
  IconMaximize,
  IconMinimize,
  IconDeviceDesktop,
  IconDeviceMobile,
  IconDeviceTablet,
  IconPlayerPlay,
  IconRefresh,
  IconTrash,
} from '@tabler/icons-vue'
import type { ComponentPreview } from '../api/catalog'
import { previewResolverPrelude } from './previewModuleResolver'
import { previewVueMajor, previewDemoEntry, previewRuntimeAssets, previewRuntimePrelude } from './previewRuntime'

interface PreviewAttribute { id?: number; name: string; description: string; dataType: string; defaultValue: string; optionalValues: string }
interface PreviewEvent { id?: number; name: string }
interface PreviewSlot { id?: number; name: string; fallbackContent: string }

const props = defineProps<{
  componentCode: string
  preview: ComponentPreview
  attributes: PreviewAttribute[]
  events: PreviewEvent[]
  slots: PreviewSlot[]
}>()

const iframe = ref<HTMLIFrameElement>()
const frameReady = ref(false)
const vueMajor = computed(() => previewVueMajor(props.preview))
const react = computed(() => /\.(tsx|jsx)$/i.test(props.preview.entryFile))
const framework = computed(() => react.value ? 'React' : 'Vue ' + (vueMajor.value || '版本待确认'))
const buildNotes = computed(() => {
  const notes = [...new Set(props.preview.warnings)]
  const failure = notes.find(note => /依赖安装(失败|异常|配置错误)|预览构建失败|React 构建失败/.test(note))
  return failure ? [failure, ...notes.filter(note => note !== failure && !/未在预览沙箱中预置|依赖未构建/.test(note))] : notes
})
const demoEntry = computed(() => previewDemoEntry(props.preview))
const demoSource = computed(() => demoEntry.value ? props.preview.files[demoEntry.value] : '')
const loading = ref(true)
const runtimeError = ref('')
const runtimeProps = ref<Record<string, unknown>>({})
const slotValues = ref<Record<string, string>>({})
const jsonValues = ref<Record<string, string>>({})
const eventLogs = ref<Array<{ name: string; payload: string; time: string }>>([])
const runtimeNotes = ref<string[]>([])
const viewport = ref<'desktop' | 'tablet' | 'mobile'>('desktop')
const activePanel = ref<'preview' | 'code'>('preview')

const panel = ref<HTMLElement>()
const showControls = ref(true)
const adjustable = computed(() => props.attributes.length > 0 || Object.keys(slotValues.value).length > 0)
const fullScreen = ref(false)
const showDemo = ref(true)
const controlErrors = ref<Record<string, string>>({})
const frameVersion = ref(0)
const timeoutMessage = '预览加载超时，请重新载入。若仍无法显示，请检查预览资源与构建日志。'
let timeout: number | undefined

function trackLoad() {
  window.clearTimeout(timeout)
  timeout = window.setTimeout(() => {
    if (loading.value) {
      loading.value = false
      runtimeError.value = timeoutMessage
    }
  }, 20000)
}

function syncFullscreen() {
  fullScreen.value = Boolean(panel.value && document.fullscreenElement === panel.value)
}

async function toggleFullscreen() {
  try {
    if (fullScreen.value) await document.exitFullscreen()
    else await panel.value?.requestFullscreen()
  } catch { ElMessage.warning('浏览器未允许全屏，请使用顶部的仅看详情') }
}

const viewportWidth = computed(() => ({ desktop: '100%', tablet: '768px', mobile: '390px' })[viewport.value])
/** 外框高度跟随组件内容，超出上限时才在框内滚动 */
const frameHeight = ref(380)
const sourceVersion = ref(0)
const sourceKey = computed(() => `${props.componentCode}:${props.preview.entryFile}:${sourceVersion.value}`)
let renderSeq = 0
let initialProps: Record<string, unknown> = {}
let initialSlots: Record<string, string> = {}
const editedProps = new Set<string>()
const editedSlots = new Set<string>()

function optionsFor(attribute: PreviewAttribute) {
  const raw = attribute.optionalValues?.trim()
  if (!raw) return []
  if (raw.startsWith('[')) {
    try {
      const items: unknown = JSON.parse(raw)
      if (Array.isArray(items) && items.every(value => ['number', 'string', 'boolean'].includes(typeof value))) return items.map(String)
    } catch { /* 兼容手工录入的非 JSON 列表 */ }
  }
  return raw.replace(/^\[|\]$/g, '').split(/[,|，]|\s+\/\s+/).map((item) => item.trim().replace(/^['"]|['"]$/g, '')).filter(Boolean)
}

function controlKind(attribute: PreviewAttribute) {
  const type = attribute.dataType.toLowerCase()
  const name = attribute.name.toLowerCase()
  const timeContext = `${props.componentCode} ${attribute.description ?? ''}`.toLowerCase()
  if ((type.includes('boolean') || type === 'bool') && !type.includes('string')) return 'boolean'
  if (optionsFor(attribute).length) return 'select'
  if ((type.includes('number') || type === 'integer') && !type.includes('string')) return 'number'
  if (type.includes('[]') || type.includes('array') || type.includes('object') || type.includes('record')) return 'json'
  if (type.includes('string') && ['modelvalue', 'value', 'min', 'max'].includes(name) && (timeContext.includes('time') || timeContext.includes('时间'))) return 'time'
  if (name.includes('color')) return 'color'
  return 'text'
}

function stripQuotes(value: string) {
  return value.trim().replace(/^['"]|['"]$/g, '')
}

function initialValue(attribute: PreviewAttribute): unknown {
  const kind = controlKind(attribute)
  const raw = attribute.defaultValue?.trim() ?? ''
  const normalized = stripQuotes(raw).toLowerCase()
  if (normalized === 'null') return null
  if (normalized === 'undefined') return undefined
  if (kind === 'boolean') return normalized === 'true'
  if (kind === 'number') return raw === '' || Number.isNaN(Number(raw)) ? 0 : Number(raw)
  if (kind === 'select') return stripQuotes(raw) || optionsFor(attribute)[0]
  if (kind === 'json') {
    if (raw) {
      try { return JSON.parse(raw) } catch { /* use a useful preview sample below */ }
    }
    const name = attribute.name.toLowerCase()
    if (name.includes('option')) return [{ label: '选项一', value: '1' }, { label: '选项二', value: '2' }]
    const type = attribute.dataType.toLowerCase()
    return type.includes('[]') || type.includes('array') ? [] : {}
  }
  return stripQuotes(raw)
}

function resetControls() {
  controlErrors.value = {}
  const nextProps: Record<string, unknown> = {}
  const nextJson: Record<string, string> = {}
  for (const attribute of props.attributes) {
    const value = initialValue(attribute)
    nextProps[attribute.name] = value
    if (controlKind(attribute) === 'json') nextJson[attribute.name] = JSON.stringify(value, null, 2)
  }
  initialProps = serializable(nextProps)
  editedProps.clear()
  editedSlots.clear()
  runtimeProps.value = nextProps
  jsonValues.value = nextJson
  slotValues.value = Object.fromEntries(props.slots.map((slot) => [slot.name, slot.fallbackContent || (slot.name === 'default' ? props.preview.defaultSlot || '预览内容' : '')]))
  const entrySource = props.preview.files[props.preview.entryFile] ?? ''
  const hasDefaultSlot = [...entrySource.matchAll(/<slot\b([^>]*)>/g)].some((match) => !/\bname\s*=/.test(match[1] ?? ''))
  if (hasDefaultSlot && !('default' in slotValues.value)) slotValues.value.default = props.preview.defaultSlot || '预览内容'
  initialSlots = { ...slotValues.value }
  eventLogs.value = []
}

function updateJson(name: string) {
  try {
    runtimeProps.value[name] = JSON.parse(jsonValues.value[name] || 'null')
    delete controlErrors.value[name]
  } catch {
    controlErrors.value[name] = `${name} 不是有效的 JSON，已保留上一次可用值。`
  }
}

function serializable<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

let renderKey = ''

function postRender(forceReload = false) {
  if (!frameReady.value || !iframe.value?.contentWindow) return
  loading.value = true
  trackLoad()
  const renderId = ++renderSeq
  // 源码包可能包含服务端打包的第三方依赖（数 MB），只在需要重新编译时才随消息下发
  const needsSource = forceReload || renderKey !== sourceKey.value
  iframe.value.contentWindow.postMessage({
    source: 'component-hub-preview-host',
    type: 'render',
    renderId,
    sourceKey: sourceKey.value,
    forceReload,
    // postMessage 会执行结构化克隆，源码字典只含字符串，无需先序列化再解析整包。
    preview: needsSource ? {
      entryFile: props.preview.entryFile,
      files: toRaw(props.preview.files),
      warnings: toRaw(props.preview.warnings),
      defaultSlot: props.preview.defaultSlot,
    } : undefined,
    componentProps: serializable(runtimeProps.value),
    demoEntry: demoEntry.value,
    demoProps: serializable(Object.fromEntries(Object.entries(runtimeProps.value).filter(([name]) => editedProps.has(name)))),
    demoSlots: Object.fromEntries(Object.entries(slotValues.value).filter(([name]) => editedSlots.has(name))),
    slots: serializable(slotValues.value),
    events: props.events.map((event) => event.name),
    vueMajor: vueMajor.value,
  }, '*')
  renderKey = sourceKey.value
}

function refreshPreview() {
  // 未收到握手或框架加载失败时需要重建 iframe，单纯发送消息无法恢复。
  const rebuild = !frameReady.value || Boolean(runtimeError.value)
  runtimeError.value = ''
  if (rebuild) {
    frameReady.value = false
    loading.value = true
    frameVersion.value++
    trackLoad()
  } else postRender(true)
}

// 部分 Vue 2 组件会在收到 props 时再次发出等值数组，避免跨窗口反复回写。
function syncModel(name: string, value: unknown) {
  const previous = runtimeProps.value[name]
  if (Object.is(previous, value)) return
  if (value && typeof value === 'object' && JSON.stringify(previous) === JSON.stringify(value)) return
  runtimeProps.value[name] = value
}

function handleFrameMessage(event: MessageEvent) {
  if (event.source !== iframe.value?.contentWindow || event.data?.source !== 'component-hub-preview-runtime') return
  if (event.data.type === 'ready') {
    frameReady.value = true
    renderKey = ''
    postRender(true)
  } else if (event.data.type === 'rendered' && event.data.renderId === renderSeq) {
    loading.value = false
    runtimeError.value = ''
  } else if (event.data.type === 'error' && event.data.renderId === renderSeq) {
    loading.value = false
    runtimeError.value = event.data.message || '组件预览运行失败'
  } else if (event.data.type === 'resize' && event.data.renderId === renderSeq) {
    const height = Math.ceil(Number(event.data.height) || 0)
    if (height > 0) frameHeight.value = Math.min(Math.max(height, 320), 1200)
  } else if (event.data.type === 'scope' && event.data.renderId === renderSeq) {
    runtimeNotes.value = Array.isArray(event.data.notes) ? event.data.notes : []
  } else if (event.data.type === 'event' && event.data.renderId === renderSeq) {
    eventLogs.value.unshift({ name: event.data.name, payload: event.data.payload || '—', time: new Date().toLocaleTimeString('zh-CN', { hour12: false }) })
    eventLogs.value = eventLogs.value.slice(0, 100)
    if (event.data.name?.startsWith('update:')) syncModel(event.data.name.slice(7), event.data.value)
    if (event.data.modelProp && Object.hasOwn(runtimeProps.value, event.data.modelProp)) syncModel(event.data.modelProp, event.data.value)
  }
}

function escapeAttribute(value: string) {
  return value.replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;')
}

// 插槽输入在预览中是纯文本，复制后也不能将其解释为模板或表达式。
function slotText(value: string) {
  if (!value.includes('{{')) return value.replaceAll('&', '&amp;').replaceAll('<', '&lt;')
  const literal = JSON.stringify(value).replaceAll('<', '\\u003c').replaceAll('&', '\\u0026').replaceAll('}', '\\u007d')
  return '{{ ' + literal + ' }}'
}

const usageCode = computed(() => {
  if (react.value) {
    const attrs = Object.entries(runtimeProps.value).map(([name, value]) => name + '={' + JSON.stringify(value) + '}')
    const tag = '<' + props.componentCode + (attrs.length ? ' ' + attrs.join(' ') : '')
    const children = slotValues.value.default
    return children && runtimeProps.value.children === undefined
      ? tag + '>{' + JSON.stringify(children) + '}</' + props.componentCode + '>'
      : tag + ' />'
  }
  const lines = Object.entries(runtimeProps.value).map(([name, value]) => {
    if (typeof value === 'string') return `  ${name}="${escapeAttribute(value)}"`
    return `  :${name}="${escapeAttribute(JSON.stringify(value) ?? 'undefined')}"`
  })
  const listeners = props.events.slice(0, 4).map((event) => `  @${event.name}="handle${event.name.split(/[-:]/).map((part) => part.charAt(0).toUpperCase() + part.slice(1)).join('')}"`)
  const bindings = [...lines, ...listeners]
  const tag = '<' + props.componentCode + (bindings.length ? '\n' + bindings.join('\n') + '\n' : '')
  const content: string[] = []
  for (const [name, value] of Object.entries(slotValues.value)) {
    if (!value) continue
    if (name === 'default') content.push('  ' + slotText(value))
    else if (/^[\w-]+$/.test(name)) {
      const binding = vueMajor.value === 2 ? 'slot="' + name + '"' : '#' + name
      content.push('  <template ' + binding + '>' + slotText(value) + '</template>')
    }
  }
  if (!content.length) return tag + (bindings.length ? '/>' : ' />')
  return tag + '>\n' + content.join('\n') + '\n</' + props.componentCode + '>'
})

const frameDocument = computed(() => {
  if (react.value) return reactPreviewFrame
  const origin = window.location.origin.replace(/&/g, '&amp;').replace(/"/g, '&quot;')
  return `<!doctype html>
<html><head><meta charset="UTF-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src ${origin} 'unsafe-inline' 'unsafe-eval'; style-src ${origin} 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'">
${previewRuntimeAssets(origin, vueMajor.value)}
<style>html,body{width:100%;margin:0}body{box-sizing:border-box;min-height:100%;padding:32px;color:#344054;background:#fff;font:14px/1.5 Inter,"PingFang SC","Microsoft YaHei",sans-serif}#preview-root{width:100%;display:flex;align-items:center;justify-content:flex-start}#preview-root>*{margin:0 auto}*{box-sizing:border-box}.runtime-empty{color:#98a2b3}</style>
</head><body><div id="preview-root"><span class="runtime-empty">正在准备预览环境…</span></div>
<script>
(() => {
  const send = (type, data = {}) => parent.postMessage({ source: 'component-hub-preview-runtime', type, ...data }, '*');
  // 组件源码与第三方依赖常引用 Node 全局变量（axios、element-ui 等会读 process.env.NODE_ENV），沙箱里补最小实现
  if (!window.process) window.process = { env: { NODE_ENV: 'production' }, platform: 'browser', browser: true, versions: {}, argv: [], cwd: () => '/', nextTick: fn => setTimeout(fn, 0) };
  if (!window.global) window.global = window;
${previewResolverPrelude}
${previewRuntimePrelude}
  const handlerName = name => {
    if (name.startsWith('update:')) return 'onUpdate:' + name.slice(7);
    return 'on' + name.split('-').map(part => part.charAt(0).toUpperCase() + part.slice(1)).join('');
  };
  const toCloneable = value => {
    try {
      const seen = new WeakSet();
      const json = JSON.stringify(value, (key, item) => {
        if (item instanceof Event) return { type: item.type };
        if (typeof item === 'object' && item) { if (seen.has(item)) return '[Circular]'; seen.add(item); }
        if (typeof item === 'function') return '[Function]';
        return item;
      });
      return json === undefined ? null : JSON.parse(json);
    } catch { return String(value); }
  };
  const safePayload = value => { const json = JSON.stringify(toCloneable(value)); return json.length > 2000 ? json.slice(0, 1997) + '...' : json; };
  // 内容高度回传宿主：外框按内容自适应，避免固定高度把组件裁掉
  let activeRenderId;
  let heightTimer;
  const reportHeight = () => {
    const root = document.getElementById('preview-root');
    const height = Math.ceil(Math.max(root ? root.scrollHeight : 0, document.body.scrollHeight));
    if (height > 0) send('resize', { renderId: activeRenderId, height: height });
  };
  if (window.ResizeObserver) new ResizeObserver(() => { clearTimeout(heightTimer); heightTimer = setTimeout(reportHeight, 60); }).observe(document.body);
  window.addEventListener('resize', () => { clearTimeout(heightTimer); heightTimer = setTimeout(reportHeight, 60); });
  let app;
  let component;
  let sourceComponent;
  let loadedKey = '';
  let loadedEntry = '';
  let styleNodes = [];
  let notes = [];
  let state;
  let queue = Promise.resolve();
  window.addEventListener('message', event => {
    const data = event.data;
    if (event.source !== parent || !data || data.source !== 'component-hub-preview-host' || data.type !== 'render') return;
    queue = queue.then(async () => {
    const renderId = data.renderId;
    activeRenderId = renderId;
    let failed = false;
    let phase = '环境初始化';
    const reportError = (error, vm, info) => {
      failed = true;
      send('scope', { renderId, notes });
      send('error', { renderId, message: runtime.errorMessage(error, vm && vm.$options && vm.$options.__file || loadedEntry, phase, info) });
      if (!app) document.getElementById('preview-root').textContent = '预览未能启动，请查看错误提示';
    };
    try {
      if (data.vueMajor === 0) throw new Error('无法确定 Vue 主版本，请明确仓库 vue 依赖并重新解析');
      const { Vue, loader, vue2 } = runtime;
      if (!Vue || !loader) throw new Error('动态预览编译器加载失败');
      const recompile = data.forceReload || loadedKey !== data.sourceKey || !component;
      if (recompile) {
        if (app) { runtime.destroy(app); app = null; }
        if (!data.preview) throw new Error('预览源码尚未就绪，请重新载入');
        loadedEntry = data.demoEntry || data.preview.entryFile;
        phase = '依赖加载与组件编译';
        styleNodes.forEach(node => node.remove()); styleNodes = [];
        document.querySelectorAll('style[data-preview-style]').forEach(node => node.remove());
        notes = [];
        const files = data.preview.files || {};
        const options = {
          moduleCache: { ...runtime.moduleCache },
          handleModule: runtime.handleModule,
          getFile: url => previewResolveModule(files, url, notes),
          addStyle(textContent) {
            const node = document.createElement('style'); node.textContent = textContent; document.head.appendChild(node); styleNodes.push(node);
          },
          log(type, ...args) { if (type === 'error') reportError(args.map(String).join(' ')); },
        };
        sourceComponent = runtime.component(await loader.loadModule(data.preview.entryFile, options));
        component = data.demoEntry ? runtime.component(await loader.loadModule(data.demoEntry, options)) : sourceComponent;
        loadedKey = data.sourceKey;
      }
      send('scope', { renderId, notes: notes });
      phase = '组件初始化';
      const componentProps = { ...(data.componentProps || {}) };
      const listeners = {};
      const definition = typeof sourceComponent === 'function' ? sourceComponent.options || {} : sourceComponent;
      const model = vue2 ? { prop: 'value', event: 'input', ...(definition.model || {}) } : null;
      const eventNames = new Set(data.events || []);
      if (model) eventNames.add(model.event);
      for (const prop of Object.keys(componentProps)) eventNames.add('update:' + prop);
      for (const name of eventNames) {
        listeners[name] = (...args) => {
          const eventData = { name, payload: safePayload(args) };
          if (name.startsWith('update:')) {
            const value = toCloneable(args[0]);
            componentProps[name.slice(7)] = value;
            eventData.value = value;
          }
          if (model && name === model.event) {
            eventData.modelProp = model.prop;
            eventData.value = toCloneable(args[0]);
          }
          send('event', { renderId, ...eventData });
        };
        if (!vue2) componentProps[handlerName(name)] = listeners[name];
      }
      const slotFunctions = Object.fromEntries(Object.entries(data.slots || {}).filter(([, value]) => value !== '').map(([name, value]) => [name, () => String(value)]));
      const demoProps = { previewProps: data.demoProps || {}, previewListeners: listeners, previewSlots: data.demoSlots || {} };
      if (!app) {
        state = vue2 ? Vue.observable({ componentProps, slotFunctions, listeners, demoProps }) : Vue.shallowReactive({ componentProps, slotFunctions, listeners, demoProps });
        const mountPoint = document.getElementById('preview-root'); mountPoint.innerHTML = '';
        runtime.configure(null, reportError);
        app = runtime.create({ render: function(h) {
          if (data.demoEntry) return vue2 ? h(component, { props: state.demoProps }) : Vue.h(component, state.demoProps);
          return vue2 ? h(component, { props: state.componentProps, on: state.listeners, scopedSlots: state.slotFunctions })
            : Vue.h(component, state.componentProps, state.slotFunctions);
        } });
        runtime.configure(app, reportError);
        phase = '组件挂载';
        runtime.mount(app, mountPoint);
      } else {
        phase = '组件更新';
        runtime.configure(app, reportError);
        state.componentProps = componentProps;
        state.slotFunctions = slotFunctions;
        state.listeners = listeners;
        state.demoProps = demoProps;
      }
      await Vue.nextTick();
      if (!failed) send('rendered', { renderId });
      setTimeout(reportHeight, 80);
    } catch (error) { reportError(error); }
    });
  });
  send('ready');
})();
<\/script></body></html>`
})

watch(framework, () => {
  frameReady.value = false
  loading.value = true
  runtimeError.value = ''
  renderKey = ''
  renderSeq++
}, { flush: 'sync' })

watch([() => props.componentCode, () => props.preview], () => {
  sourceVersion.value++
  runtimeNotes.value = []
  controlErrors.value = {}
  showDemo.value = true
  trackLoad()
  nextTick(() => postRender(true))
})
watch(() => [props.componentCode, props.attributes, props.slots], resetControls, { deep: true })
watch([runtimeProps, slotValues], () => {
  for (const [name, value] of Object.entries(runtimeProps.value)) {
    if (JSON.stringify(value) !== JSON.stringify(initialProps[name])) editedProps.add(name)
  }
  for (const [name, value] of Object.entries(slotValues.value)) if (value !== initialSlots[name]) editedSlots.add(name)
  postRender()
}, { deep: true })
onBeforeMount(() => window.addEventListener('message', handleFrameMessage))
onMounted(() => {
  resetControls()
  if (loading.value) trackLoad()
  document.addEventListener('fullscreenchange', syncFullscreen)
})
onBeforeUnmount(() => {
  window.clearTimeout(timeout)
  window.removeEventListener('message', handleFrameMessage)
  document.removeEventListener('fullscreenchange', syncFullscreen)
})
const currentCode = computed(() => showDemo.value && demoSource.value ? demoSource.value : usageCode.value)
async function copyPreviewCode(currentTab = true) {
  if (await copyText(currentTab ? currentCode.value : usageCode.value)) ElMessage.success('使用代码已复制')
  else ElMessage.warning('复制失败，请手动选择代码')
}
</script>

<template>
  <section ref="panel" class="live-preview-card">
    <header class="live-preview-head">
      <div class="preview-tabs">
        <button :aria-pressed="activePanel === 'preview'" :class="{ active: activePanel === 'preview' }" @click="activePanel = 'preview'"><IconPlayerPlay :size="15" />预览</button>
        <button :aria-pressed="activePanel === 'code'" :class="{ active: activePanel === 'code' }" @click="activePanel = 'code'"><IconCode :size="15" />代码</button>
      </div>
      <div class="stage-actions">
        <button v-if="adjustable && activePanel === 'preview'" :aria-expanded="showControls" :title="showControls ? '收起参数' : '展开参数'" @click="showControls = !showControls"><IconAdjustmentsHorizontal :size="17" />参数</button>
        <button v-if="activePanel === 'preview'" title="复制当前参数对应的使用代码" aria-label="复制用法" @click="copyPreviewCode(false)"><IconCopy :size="16" /><span>复制用法</span></button>
        <button :title="fullScreen ? '退出全屏' : '全屏预览'" :aria-label="fullScreen ? '退出全屏' : '全屏预览'" @click="toggleFullscreen">
          <IconMinimize v-if="fullScreen" :size="17" /><IconMaximize v-else :size="17" />
        </button>
      </div>
    </header>

    <details v-if="buildNotes.length" class="preview-notes">
      <summary>构建提示 · {{ buildNotes.length }} 项<span>{{ buildNotes[0] }}</span></summary>
      <ul><li v-for="note in buildNotes" :key="note">{{ note }}</li></ul>
    </details>
    <div v-if="runtimeNotes.length" class="preview-warning"><b>运行期降级</b><span>{{ runtimeNotes.join('；') }}</span></div>
    <div v-if="demoEntry" class="preview-warning"><b>组件演示</b><span>示例页引用真实组件并提供演示数据；修改参数会覆盖对应值，上传等请求在示例中模拟。</span></div>

    <div v-show="activePanel === 'preview'" class="live-preview-workbench" :class="{ 'stage-only': !adjustable || !showControls }">
      <div class="preview-stage-column">
        <div class="preview-toolbar">
          <div><button title="桌面宽度" aria-label="桌面宽度" :class="{ active: viewport === 'desktop' }" @click="viewport = 'desktop'"><IconDeviceDesktop :size="17" /></button><button title="平板宽度" aria-label="平板宽度" :class="{ active: viewport === 'tablet' }" @click="viewport = 'tablet'"><IconDeviceTablet :size="17" /></button><button title="手机宽度" aria-label="手机宽度" :class="{ active: viewport === 'mobile' }" @click="viewport = 'mobile'"><IconDeviceMobile :size="17" /></button></div>
          <button class="refresh-preview" @click="refreshPreview"><IconRefresh :size="16" />重新载入</button>
        </div>
        <div class="preview-stage" :class="{ failed: runtimeError }">
          <div class="preview-frame-shell" :style="{ width: viewportWidth, height: `${frameHeight}px` }">
            <iframe :key="framework + frameVersion" ref="iframe" title="组件动态预览" sandbox="allow-scripts" :srcdoc="frameDocument" />
            <div v-if="loading" class="preview-loading"><IconRefresh class="spin" :size="22" /><span>正在编译组件…</span></div>
          </div>
        </div>
        <div v-if="runtimeError" class="preview-error" role="alert">
          <div class="preview-error-head">
            <div class="preview-error-copy">
              <b>预览暂不可用</b>
              <span>动态示例未能运行。你可以继续阅读用法、查看示例源码，或展开维护诊断排查。</span>
            </div>
            <button type="button" class="preview-error-action" @click="activePanel = 'code'">查看使用代码</button>
          </div>
          <details class="preview-error-details">
            <summary>查看维护诊断</summary>
            <p>组件 {{ componentCode }} · {{ framework }}</p>
            <p>入口 {{ preview.entryFile }}</p>
            <p>{{ runtimeError }}</p>
          </details>
        </div>
      </div>

      <aside v-if="adjustable" v-show="showControls" class="preview-controls">
        <div class="preview-controls-title"><div><b>参数配置</b><span>{{ attributes.length }} 项</span></div><button title="恢复默认参数" @click="resetControls"><IconRefresh :size="15" /></button></div>
        <div v-if="attributes.length" class="preview-control-list">
          <label v-for="attribute in attributes" :key="attribute.id ?? attribute.name">
            <span><b>{{ attribute.name }}</b><code>{{ attribute.dataType }}</code></span>
            <el-switch v-if="controlKind(attribute) === 'boolean'" v-model="runtimeProps[attribute.name] as boolean" />
            <el-input-number v-else-if="controlKind(attribute) === 'number'" v-model="runtimeProps[attribute.name] as number" controls-position="right" />
            <el-select v-else-if="controlKind(attribute) === 'select'" v-model="runtimeProps[attribute.name] as string"><el-option v-for="option in optionsFor(attribute)" :key="option" :label="option" :value="option" /></el-select>
            <input v-else-if="controlKind(attribute) === 'time'" v-model="runtimeProps[attribute.name] as string" class="preview-native-control" type="time" />
            <input v-else-if="controlKind(attribute) === 'color'" v-model="runtimeProps[attribute.name] as string" type="color" />
            <textarea v-else-if="controlKind(attribute) === 'json'" v-model="jsonValues[attribute.name]" rows="4" spellcheck="false" @change="updateJson(attribute.name)" />
            <el-input v-else v-model="runtimeProps[attribute.name] as string" clearable />
            <small v-if="controlErrors[attribute.name]" role="alert" class="field-issue">{{ controlErrors[attribute.name] }}</small>
            <small v-else>{{ attribute.description || '暂无参数说明' }}</small>
          </label>
        </div>
        <p v-else class="preview-control-empty">当前组件没有可调 Attributes。</p>
        <div v-if="Object.keys(slotValues).length" class="preview-slot-controls"><b>Slots 内容</b><label v-for="(_, name) in slotValues" :key="name"><span>{{ name }}</span><el-input v-model="slotValues[name]" /></label></div>
      </aside>
    </div>

    <div v-if="activePanel === 'code'" class="preview-code-panel">
      <div>
        <span><IconCode :size="16" />{{ showDemo && demoEntry ? '组件演示 SFC' : '当前参数用法' }}</span>
        <button v-if="demoEntry" class="copy-preview" @click="showDemo = !showDemo">{{ showDemo ? '查看当前用法' : '查看完整演示' }}</button>
        <button class="copy-preview" type="button" @click="copyPreviewCode()"><IconCopy :size="15" />复制</button>
      </div>
      <pre><SourceText :source="currentCode" /></pre>
    </div>

    <section v-if="events.length || eventLogs.length" class="preview-events">
      <header><div><b>事件日志</b><span>{{ eventLogs.length }} 条记录</span></div><button :disabled="!eventLogs.length" @click="eventLogs = []"><IconTrash :size="15" />清空</button></header>
      <div v-if="eventLogs.length" class="preview-event-list"><span v-for="(item, index) in eventLogs.slice(0, 8)" :key="`${item.time}-${index}`"><time>{{ item.time }}</time><code>{{ item.name }}</code><em>{{ item.payload }}</em></span></div>
      <p v-else>等待组件触发事件…</p>
    </section>
  </section>
</template>

<style scoped>
.live-preview-card { margin-top: 16px; box-shadow: none; }
.live-preview-head { min-height: 52px; flex-direction: row; align-items: center; padding: 9px 12px; gap: 6px; }
.stage-actions { display: flex; align-items: center; gap: 4px; }
.stage-actions button { display: inline-flex; align-items: center; gap: 6px; background: none; color: var(--text-muted); font-size: 14px; border: none; border-radius: 6px; padding: 7px 9px; cursor: pointer; }
.stage-actions button:is(:hover,[aria-expanded=true]) { background: var(--color-primary-soft); color: var(--color-primary); }
.live-preview-workbench { min-height: 0; }
.stage-only { grid-template-columns: minmax(0,1fr) !important; }
.stage-only .preview-stage-column { border: 0; }
.preview-stage { min-height: 0; padding: 12px; background: radial-gradient(var(--line-strong) 0.7px, transparent 0.8px) 0 0 / 14px 14px var(--surface-subtle); }
.preview-stage.failed { height: 0; padding: 0; overflow: hidden; }
.preview-frame-shell { border-color: var(--line); }
.preview-loading { background: var(--surface); }
.preview-controls-title > div { display: flex; align-items: baseline; gap: 8px; }
.preview-controls-title b, .preview-control-list label > span b { font-size: 14px; }
.preview-control-list small.field-issue { color: var(--color-danger); }
.preview-notes { padding: 10px 14px; background: var(--color-warning-soft); color: var(--color-warning); overflow-wrap: anywhere; font-size: 13px; line-height: 1.7; }
.preview-notes summary { cursor: pointer; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.preview-notes summary span { margin-left: 14px; }
.preview-notes ul { padding: 8px 0 0 20px; }
.preview-notes[open] summary span { display: none; }
.live-preview-card:fullscreen { margin: 0; padding: 12px; overflow: auto; }
.live-preview-card:fullscreen .preview-stage { min-height: calc(100dvh - 200px); align-items: center; }
.live-preview-card:fullscreen .preview-controls { max-height: calc(100dvh - 100px); }
.live-preview-card:fullscreen .preview-frame-shell { min-height: 65dvh; }
@media (min-width: 1181px) {
  .live-preview-workbench:not(.stage-only) { grid-template-columns: minmax(0,1fr) clamp(220px,18vw,300px); }
}
@media (max-width: 600px) {
  .stage-actions button { gap: 3px; padding: 6px; font-size: 13px; }
  .stage-actions span { display: none; }
  .live-preview-head { padding: 8px; flex-wrap: wrap; }
  .preview-stage { padding: 6px; }
  .preview-tabs button { padding-inline: 7px; }
}
</style>
