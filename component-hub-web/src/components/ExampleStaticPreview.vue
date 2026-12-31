<script setup lang="ts">
import { computed, onBeforeMount, onBeforeUnmount, onMounted, ref, toRaw, watch } from 'vue'
import { IconAlertTriangle, IconRefresh } from '@tabler/icons-vue'
import type { ComponentExample, ComponentPreview } from '../api/catalog'
import { previewResolverPrelude } from './previewModuleResolver'
import { previewVueMajor, previewRuntimeAssets, previewRuntimePrelude } from './previewRuntime'

type ExampleStatus = 'preparing' | 'rendering' | 'ready' | 'error' | 'unsupported'

const props = defineProps<{
  example: Pick<ComponentExample, 'title' | 'framework' | 'description' | 'sourceCode'>
  componentCode: string
  preview?: ComponentPreview
}>()

const iframe = ref<HTMLIFrameElement>()
const host = ref<HTMLElement>()
/** 没有 IntersectionObserver 时（例如测试环境）直接渲染，避免示例一直停在占位状态 */
const visible = ref(typeof IntersectionObserver === 'undefined')
const status = ref<ExampleStatus>('preparing')
const message = ref('')
const warning = ref('')
const runtimeNotes = ref<string[]>([])
const frameHeight = ref(150)
const frameReady = ref(false)
const vueMajor = computed(() => previewVueMajor(props.preview, props.example.framework))
let renderSeq = 0
let observer: IntersectionObserver | null = null

const entryName = computed(() => {
  const entry = props.preview?.entryFile ?? ''
  return (entry.split('/').pop() ?? '').replace(/\.\w+$/, '')
})

const isVueExample = computed(() => {
  const framework = (props.example.framework ?? '').trim().toLowerCase()
  if (framework) return framework.startsWith('vue')
  const source = props.example.sourceCode ?? ''
  return !/\breact\b/i.test(source) && /<\/?[a-zA-Z][\w:-]*/.test(source)
})

/** 把示例源码规范成可加载的模块；返回 null 表示该示例不支持静态运行 */
function normalizeSource(raw: string) {
  const source = (raw ?? '').replace(/\u0000/g, '').trim()
  if (!source) return null
  if (/<template[\s>]/i.test(source)) return { extension: 'vue', code: source }
  if (/<script[\s>]/i.test(source)) return null
  if (/<\/?[a-zA-Z][\w:-]*[^<>]*>/.test(source)) return { extension: 'vue', code: `<template>\n${source}\n</template>` }
  return null
}

/** 当前示例是否真的能进沙箱运行：非 Vue 或没有可运行模板时都退化为源码说明 */
const normalizedSource = computed(() => normalizeSource(props.example.sourceCode ?? ''))
const runtimeAvailable = computed(() => isVueExample.value && normalizedSource.value !== null)
const unsupportedMessage = computed(() => isVueExample.value
  ? '该示例没有可直接运行的前端模板，请参考下方源码接入。'
  : `该示例标注为 ${props.example.framework || '其他'} 框架，暂不提供静态运行效果，请参考下方源码。`)

function postRender() {
  if (!runtimeAvailable.value) {
    status.value = 'unsupported'
    message.value = unsupportedMessage.value
    return
  }
  const normalized = normalizedSource.value!
  if (!frameReady.value || !iframe.value?.contentWindow) return
  renderSeq += 1
  status.value = 'rendering'
  message.value = ''
  warning.value = ''
  iframe.value.contentWindow.postMessage({
    source: 'component-hub-example-host',
    type: 'render',
    renderId: renderSeq,
    exampleFile: `example-${renderSeq}.${normalized.extension}`,
    exampleSource: normalized.code,
    componentCode: props.componentCode,
    entryName: entryName.value,
    componentEntry: props.preview?.entryFile ?? '',
    componentFiles: toRaw(props.preview?.files ?? {}),
    vueMajor: vueMajor.value,
  }, '*')
}

function handleFrameMessage(event: MessageEvent) {
  if (event.source !== iframe.value?.contentWindow || event.data?.source !== 'component-hub-example-runtime') return
  const type = event.data.type
  if (type === 'ready') {
    frameReady.value = true
    postRender()
  } else if (type === 'rendered' && event.data.renderId === renderSeq) {
    status.value = 'ready'
  } else if (type === 'error' && event.data.renderId === renderSeq) {
    status.value = 'error'
    message.value = event.data.message || '示例运行失败，请参考下方源码。'
  } else if (type === 'warning' && event.data.renderId === renderSeq) {
    warning.value = event.data.message || ''
  } else if (type === 'notes' && event.data.renderId === renderSeq) {
    runtimeNotes.value = Array.isArray(event.data.notes) ? event.data.notes : []
  } else if (type === 'resize' && event.data.renderId === renderSeq) {
    const height = Number(event.data.height)
    if (Number.isFinite(height) && height > 0) frameHeight.value = Math.min(Math.max(Math.ceil(height), 96), 520)
  }
}

const frameDocument = computed(() => {
  const origin = window.location.origin.replace(/&/g, '&amp;').replace(/"/g, '&quot;')
  return `<!doctype html>
<html><head><meta charset="UTF-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src ${origin} 'unsafe-inline' 'unsafe-eval'; style-src ${origin} 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'">
${previewRuntimeAssets(origin, vueMajor.value)}
<style>html,body{width:100%;margin:0}body{box-sizing:border-box;padding:24px;color:#344054;background:#fff;font:14px/1.6 Inter,"PingFang SC","Microsoft YaHei",sans-serif}#example-root{min-height:52px}*{box-sizing:border-box}.runtime-empty{color:#98a2b3;font-size:13px}</style>
</head><body><div id="example-root"><span class="runtime-empty">正在准备示例环境…</span></div>
<script>
(() => {
  const send = (type, data) => parent.postMessage(Object.assign({ source: 'component-hub-example-runtime', type: type }, data || {}), '*');
  // 组件源码与第三方依赖常引用 Node 全局变量（axios、element-ui 等会读 process.env.NODE_ENV），沙箱里补最小实现
  if (!window.process) window.process = { env: { NODE_ENV: 'production' }, platform: 'browser', browser: true, versions: {}, argv: [], cwd: () => '/', nextTick: fn => setTimeout(fn, 0) };
  if (!window.global) window.global = window;
${previewResolverPrelude}
${previewRuntimePrelude}
  const root = () => document.getElementById('example-root');
  let activeRenderId;
  const reportHeight = () => {
    const node = root();
    const height = Math.ceil((node ? node.scrollHeight : 0) + 48);
    if (height > 0) send('resize', { renderId: activeRenderId, height: height });
  };
  let app;
  let timer;
  let queue = Promise.resolve();
  if (window.ResizeObserver) new ResizeObserver(() => { clearTimeout(timer); timer = setTimeout(reportHeight, 60); }).observe(document.body);
  window.addEventListener('message', event => {
    const data = event.data;
    if (event.source !== parent || !data || data.source !== 'component-hub-example-host' || data.type !== 'render') return;
    queue = queue.then(async () => {
    const renderId = data.renderId;
    activeRenderId = renderId;
    let failed = false;
    let phase = '环境初始化';
    let activeFile = data.exampleFile;
    const notes = [];
    const reportError = (error, vm, info) => {
      failed = true;
      send('notes', { renderId, notes });
      send('error', { renderId, message: runtime.errorMessage(error, vm && vm.$options && vm.$options.__file || activeFile, phase, info) });
      if (!app) root().textContent = '示例未能启动，请查看错误提示';
    };
    try {
      if (data.vueMajor === 0) throw new Error('无法确定 Vue 主版本，请明确仓库 vue 依赖并重新解析');
      const { Vue, loader } = runtime;
      if (!Vue || !loader) throw new Error('示例静态运行环境加载失败');
      const files = Object.assign({}, data.componentFiles || {});
      files[data.exampleFile] = data.exampleSource;
      document.querySelectorAll('style[data-preview-style]').forEach(node => node.remove());
      phase = '依赖加载与示例编译';
      const options = {
        moduleCache: { ...runtime.moduleCache },
        handleModule: runtime.handleModule,
        getFile: url => previewResolveModule(files, url, notes, {
          componentEntry: data.componentEntry,
          componentCode: data.componentCode,
        }),
        addStyle: textContent => { const node = document.createElement('style'); node.textContent = textContent; node.setAttribute('data-preview-style', 'sfc'); document.head.appendChild(node); },
        log: (type, ...args) => { if (type === 'error') reportError(args.map(String).join(' ')); },
      };
      let componentModule = null;
      let componentError = '';
      if (data.componentEntry) {
        try {
          activeFile = data.componentEntry;
          componentModule = await loader.loadModule(data.componentEntry, options);
        } catch (error) {
          componentModule = null;
          componentError = error && error.message ? error.message : String(error);
        }
      }
      activeFile = data.exampleFile;
      const exampleModule = await loader.loadModule(data.exampleFile, options);
      if (app) { runtime.destroy(app); app = null; }
      const mountPoint = root();
      mountPoint.innerHTML = '';
      const components = {};
      const component = componentModule ? runtime.component(componentModule) : null;
      if (component) {
        const names = [data.componentCode, previewPascalCase(data.componentCode), data.entryName, previewPascalCase(data.entryName), 'HubComponent'];
        names.forEach(name => { if (name) components[name] = component; });
      }
      phase = '示例初始化';
      runtime.configure(null, reportError);
      app = runtime.create(runtime.component(exampleModule), components);
      runtime.configure(app, reportError);
      phase = '示例挂载';
      runtime.mount(app, mountPoint);
      // 组件本体加载失败时必须说出真正的原因，否则维护者只会看到“没有可用的预览源码包”
      const referenced = previewPlainText(data.componentCode)
        && previewPlainText(data.exampleSource).indexOf(previewPlainText(data.componentCode)) >= 0;
      if (componentError) {
        send('warning', { renderId, message: '组件本体未能加载：' + componentError });
      } else if (!component && !data.componentEntry && referenced) {
        send('warning', { renderId, message: '该组件没有预览源码包，示例中的组件不会渲染；重新解析组件即可生成。' });
      } else if (!component && referenced) {
        send('warning', { renderId, message: '组件本体的预览源码包不完整，示例中的组件不会渲染。' });
      }
      send('notes', { renderId, notes: notes });
      await Vue.nextTick();
      if (!failed) send('rendered', { renderId });
      setTimeout(reportHeight, 80);
    } catch (error) {
      reportError(error);
    }
    });
  });
  send('ready');
})();
<\/script></body></html>`
})

watch(vueMajor, () => {
  frameReady.value = false
  status.value = 'preparing'
  renderSeq++
}, { flush: 'sync' })

watch(
  [() => props.componentCode, () => props.example.sourceCode, () => props.example.framework, () => props.preview],
  () => {
    warning.value = ''
    runtimeNotes.value = []
    if (!runtimeAvailable.value) {
      frameReady.value = false
      status.value = 'unsupported'
      message.value = unsupportedMessage.value
      return
    }
    if (status.value === 'unsupported') status.value = 'preparing'
    message.value = ''
    if (!frameReady.value) return
    postRender()
  },
)

onBeforeMount(() => window.addEventListener('message', handleFrameMessage))
onMounted(() => {
  const node = host.value
  if (!node || typeof IntersectionObserver === 'undefined') {
    visible.value = true
    return
  }
  observer = new IntersectionObserver((entries) => {
    if (!entries.some((entry) => entry.isIntersecting)) return
    visible.value = true
    observer?.disconnect()
    observer = null
  })
  observer.observe(node)
})
onBeforeUnmount(() => {
  window.removeEventListener('message', handleFrameMessage)
  observer?.disconnect()
  observer = null
})
</script>

<template>
  <div ref="host" class="example-preview" :class="`is-${status}`">
    <template v-if="runtimeAvailable && visible">
      <iframe :key="vueMajor" ref="iframe" class="example-frame" :style="{ height: `${frameHeight}px`, visibility: status === 'error' ? 'hidden' : 'visible' }" title="示例静态运行效果" sandbox="allow-scripts" :srcdoc="frameDocument" />
      <div v-if="status === 'rendering' || status === 'preparing'" class="example-overlay"><IconRefresh class="spin" :size="17" /><span>正在渲染示例…</span></div>
      <div v-else-if="status === 'error'" class="example-overlay error" role="alert">
        <div class="example-alert-card">
          <div class="example-alert-head">
            <span class="example-alert-icon"><IconAlertTriangle :size="17" /></span>
            <div class="example-alert-copy">
              <b>示例暂不可直接运行</b>
              <p>可切换至「源码」页签参考接入，或展开详情查看原因。</p>
            </div>
            <div class="example-alert-actions">
              <button type="button" class="example-retry-btn" @click="postRender"><IconRefresh :size="14" />重试</button>
            </div>
          </div>
          <details class="example-alert-details">
            <summary>查看详情</summary>
            <p>{{ message || '示例暂不可运行，请参考源码接入。' }}</p>
            <p v-if="runtimeNotes.length" class="example-alert-notes">{{ runtimeNotes.join('；') }}</p>
          </details>
        </div>
      </div>
    </template>
    <p v-else-if="!runtimeAvailable" class="example-unsupported"><IconAlertTriangle :size="17" /><span>{{ message || unsupportedMessage }}</span></p>
    <p v-if="warning && status === 'ready'" class="example-warning"><IconAlertTriangle :size="15" /><span>{{ warning }}</span></p>
    <p v-if="runtimeNotes.length && status !== 'error'" class="example-warning"><IconAlertTriangle :size="15" /><span>{{ runtimeNotes.join('；') }}</span></p>
  </div>
</template>
