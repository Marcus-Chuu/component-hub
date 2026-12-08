<script setup lang="ts">
import { computed, nextTick, onBeforeMount, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import {
  IconCode,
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
  return raw.replace(/^\[|\]$/g, '').split(/[,|]/).map((item) => item.trim().replace(/^['"]|['"]$/g, '')).filter(Boolean)
}

function controlKind(attribute: PreviewAttribute) {
  const type = attribute.dataType.toLowerCase()
  const name = attribute.name.toLowerCase()
  const timeContext = `${props.componentCode} ${attribute.description ?? ''}`.toLowerCase()
  if (optionsFor(attribute).length) return 'select'
  if ((type.includes('boolean') || type === 'bool') && !type.includes('string')) return 'boolean'
  if ((type.includes('number') || type.includes('integer')) && !type.includes('string')) return 'number'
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
  if (kind === 'boolean') return raw.toLowerCase() === 'true'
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
    runtimeError.value = ''
  } catch {
    runtimeError.value = `${name} 不是有效的 JSON，已保留上一次可用值。`
  }
}

function serializable<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T
}

let renderKey = ''

function postRender(forceReload = false) {
  if (!frameReady.value || !iframe.value?.contentWindow) return
  loading.value = true
  const renderId = ++renderSeq
  // 源码包可能包含服务端打包的第三方依赖（数 MB），只在需要重新编译时才随消息下发
  const needsSource = forceReload || renderKey !== sourceKey.value
  iframe.value.contentWindow.postMessage({
    source: 'component-hub-preview-host',
    type: 'render',
    renderId,
    sourceKey: sourceKey.value,
    forceReload,
    preview: needsSource ? serializable(props.preview) : undefined,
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
  runtimeError.value = ''
  postRender(true)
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
    if (event.data.name?.startsWith('update:')) runtimeProps.value[event.data.name.slice(7)] = event.data.value
    if (event.data.modelProp && Object.hasOwn(runtimeProps.value, event.data.modelProp)) runtimeProps.value[event.data.modelProp] = event.data.value
  }
}

function displayValue(value: unknown) {
  if (value === undefined) return 'undefined'
  if (value === null) return 'null'
  if (typeof value === 'string') return `'${value.replace(/'/g, "\\'")}'`
  return JSON.stringify(value) ?? String(value)
}

const usageCode = computed(() => {
  const lines = Object.entries(runtimeProps.value).map(([name, value]) => {
    if (typeof value === 'string') return `  ${name}="${value}"`
    return `  :${name}="${displayValue(value).replace(/"([^\"]+)":/g, '$1:')}"`
  })
  const listeners = props.events.slice(0, 4).map((event) => `  @${event.name}="handle${event.name.split(/[-:]/).map((part) => part.charAt(0).toUpperCase() + part.slice(1)).join('')}"`)
  const defaultSlot = slotValues.value.default
  return `<${props.componentCode}\n${[...lines, ...listeners].join('\n')}\n>${defaultSlot ? `\n  ${defaultSlot}\n` : ''}</${props.componentCode}>`
})

const frameDocument = computed(() => {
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

watch(vueMajor, () => {
  frameReady.value = false
  loading.value = true
  runtimeError.value = ''
  renderKey = ''
  renderSeq++
}, { flush: 'sync' })

watch(() => [props.componentCode, props.preview], () => {
  sourceVersion.value++
  runtimeNotes.value = []
  nextTick(() => postRender(true))
}, { deep: true })
watch(() => [props.componentCode, props.attributes, props.slots], resetControls, { deep: true })
watch(runtimeProps, () => {
  for (const [name, value] of Object.entries(runtimeProps.value)) {
    if (JSON.stringify(value) !== JSON.stringify(initialProps[name])) editedProps.add(name)
  }
  postRender()
}, { deep: true })
watch(slotValues, () => {
  for (const [name, value] of Object.entries(slotValues.value)) if (value !== initialSlots[name]) editedSlots.add(name)
  postRender()
}, { deep: true })
onBeforeMount(() => window.addEventListener('message', handleFrameMessage))
onMounted(() => resetControls())
onBeforeUnmount(() => window.removeEventListener('message', handleFrameMessage))
</script>

<template>
  <section class="live-preview-card">
    <header class="live-preview-head">
      <div><span><IconPlayerPlay :size="17" />LIVE PREVIEW</span><h2>动态预览</h2><p>调整参数即可查看真实组件的运行效果，交互事件会记录在下方。</p></div>
      <div class="preview-tabs"><button :class="{ active: activePanel === 'preview' }" @click="activePanel = 'preview'"><IconPlayerPlay :size="15" />预览</button><button :class="{ active: activePanel === 'code' }" @click="activePanel = 'code'"><IconCode :size="15" />代码</button></div>
    </header>

    <div v-if="preview.warnings.length" class="preview-warning"><b>预览范围提示</b><span>{{ preview.warnings.join('；') }}</span></div>
    <div v-if="runtimeNotes.length" class="preview-warning"><b>运行期降级</b><span>{{ runtimeNotes.join('；') }}</span></div>
    <div v-if="demoEntry" class="preview-warning"><b>组件演示</b><span>示例页引用真实组件并提供演示数据；修改参数会覆盖对应值，上传等请求在示例中模拟。</span></div>

    <div v-if="activePanel === 'preview'" class="live-preview-workbench">
      <div class="preview-stage-column">
        <div class="preview-toolbar">
          <div><button title="桌面宽度" aria-label="桌面宽度" :class="{ active: viewport === 'desktop' }" @click="viewport = 'desktop'"><IconDeviceDesktop :size="17" /></button><button title="平板宽度" aria-label="平板宽度" :class="{ active: viewport === 'tablet' }" @click="viewport = 'tablet'"><IconDeviceTablet :size="17" /></button><button title="手机宽度" aria-label="手机宽度" :class="{ active: viewport === 'mobile' }" @click="viewport = 'mobile'"><IconDeviceMobile :size="17" /></button></div>
          <button class="refresh-preview" @click="refreshPreview"><IconRefresh :size="16" />重新载入</button>
        </div>
        <div class="preview-stage">
          <div class="preview-frame-shell" :style="{ width: viewportWidth, height: `${frameHeight}px` }">
            <iframe :key="vueMajor" ref="iframe" title="组件动态预览" sandbox="allow-scripts" :srcdoc="frameDocument" />
            <div v-if="loading" class="preview-loading"><IconRefresh class="spin" :size="22" /><span>正在编译组件…</span></div>
          </div>
        </div>
        <div v-if="runtimeError" class="preview-error"><b>预览暂不可用</b><span>{{ runtimeError }}</span></div>
      </div>

      <aside class="preview-controls">
        <div class="preview-controls-title"><div><b>参数配置</b><span>{{ attributes.length }} 个 Attributes</span></div><button title="恢复默认参数" @click="resetControls"><IconRefresh :size="15" /></button></div>
        <div v-if="attributes.length" class="preview-control-list">
          <label v-for="attribute in attributes" :key="attribute.id ?? attribute.name">
            <span><b>{{ attribute.name }}</b><code>{{ attribute.dataType }}</code></span>
            <el-switch v-if="controlKind(attribute) === 'boolean'" v-model="runtimeProps[attribute.name]" />
            <el-input-number v-else-if="controlKind(attribute) === 'number'" v-model="runtimeProps[attribute.name] as number" controls-position="right" />
            <el-select v-else-if="controlKind(attribute) === 'select'" v-model="runtimeProps[attribute.name]"><el-option v-for="option in optionsFor(attribute)" :key="option" :label="option" :value="option" /></el-select>
            <input v-else-if="controlKind(attribute) === 'time'" v-model="runtimeProps[attribute.name] as string" class="preview-native-control" type="time" />
            <input v-else-if="controlKind(attribute) === 'color'" v-model="runtimeProps[attribute.name] as string" type="color" />
            <textarea v-else-if="controlKind(attribute) === 'json'" v-model="jsonValues[attribute.name]" rows="4" spellcheck="false" @change="updateJson(attribute.name)" />
            <el-input v-else v-model="runtimeProps[attribute.name] as string" clearable />
            <small>{{ attribute.description || '暂无参数说明' }}</small>
          </label>
        </div>
        <p v-else class="preview-control-empty">当前组件没有可调 Attributes。</p>
        <div v-if="Object.keys(slotValues).length" class="preview-slot-controls"><b>Slots 内容</b><label v-for="(_, name) in slotValues" :key="name"><span>{{ name }}</span><el-input v-model="slotValues[name]" /></label></div>
      </aside>
    </div>

    <div v-else class="preview-code-panel"><div><span><IconCode :size="16" />{{ demoEntry ? '模型生成的组件演示 SFC' : '当前参数对应的使用代码' }}</span></div><pre><code>{{ demoSource || usageCode }}</code></pre></div>

    <section class="preview-events">
      <header><div><b>事件日志</b><span>操作预览组件后可在这里核对 Events 参数</span></div><button :disabled="!eventLogs.length" @click="eventLogs = []"><IconTrash :size="15" />清空</button></header>
      <div v-if="eventLogs.length" class="preview-event-list"><span v-for="(item, index) in eventLogs.slice(0, 8)" :key="`${item.time}-${index}`"><time>{{ item.time }}</time><code>{{ item.name }}</code><em>{{ item.payload }}</em></span></div>
      <p v-else>等待组件触发事件…</p>
    </section>
  </section>
</template>
