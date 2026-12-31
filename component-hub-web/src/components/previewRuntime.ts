import type { ComponentPreview } from '../api/catalog'

/** Demo metadata never changes the canonical source entry used by documentation examples. */
export function previewDemoEntry(preview: ComponentPreview): string | undefined {
  try {
    const demo = JSON.parse(preview.files['__preview_demo__.json'] || '{}')
    if (demo.generatedBy !== 'MODEL' || demo.componentEntry !== preview.entryFile
      || typeof demo.entryFile !== 'string' || !/^\.component-hub-preview\/[a-f0-9]{64}\.vue$/.test(demo.entryFile)
      || typeof preview.files[demo.entryFile] !== 'string' || !preview.files[demo.entryFile].trim()) return undefined
    return demo.entryFile
  } catch { return undefined }
}

/** Repository metadata is persisted inside the source bundle (backward-compatible filesJson). */
export function previewVueMajor(preview?: ComponentPreview, framework = ''): 0 | 2 | 3 {
  const metadata = preview?.files['__preview_runtime__.json']
  if (metadata) {
    try {
      const major = JSON.parse(metadata).vueMajor
      return major === 2 || major === 3 ? major : 0
    } catch { return 0 }
  }
  // An explicit example framework is useful for standalone/legacy examples, not an unversioned guess.
  return /^vue\s*2(?:\D|$)/i.test(framework.trim()) ? 2 : 3
}

export function previewRuntimeAssets(origin: string, major: number) {
  const vue2 = major === 2
  return `<link rel="stylesheet" href="${origin}/preview-vendor/${vue2 ? 'element-ui.css' : 'element-plus.css'}">
<script src="${origin}/preview-vendor/${vue2 ? 'vue2.min.js' : 'vue.global.prod.js'}"><\/script>
<script src="${origin}/preview-vendor/${vue2 ? 'vue2' : 'vue3'}-sfc-loader.js"><\/script>
<script src="${origin}/preview-vendor/${vue2 ? 'element-ui.js' : 'element-plus.min.js'}"><\/script>`
}

/** Serialized as one closure to keep minifier renaming safe inside srcdoc. */
function createRuntimeAdapter() {
  const Vue = (window as any).Vue
  const vue2 = Vue?.version?.startsWith('2.')
  const plugin = vue2 ? (window as any).ELEMENT : (window as any).ElementPlus
  const loader = (window as any)[vue2 ? 'vue2-sfc-loader' : 'vue3-sfc-loader']
  if (vue2 && plugin) Vue.use(plugin)
  // Vue 2.7 的内置组合式 API 与组件共用同一个响应式系统。旧项目仍使用插件的导入名。
  const moduleCache: Record<string, any> = vue2 ? { vue: Vue, 'element-ui': plugin } : { vue: Vue, 'element-plus': plugin }
  if (vue2 && typeof Vue.defineComponent === 'function' && typeof Vue.ref === 'function') {
    const composition = { ...Vue, __esModule: true, default: {
      install(target: any) {
        if (target !== Vue) throw new Error('组合式 API 必须使用预览沙箱内的 Vue 实例')
        // Vue 2.7 已内置 setup，无需再注册 Vue 2.6 插件的全局 mixin。
      },
    } }
    moduleCache['@vue/composition-api'] = composition
  }
  const installSafeGlobals = (target: any) => {
    if (!target) return
    if (!('$t' in target)) target.$t = (key: any) => String(key ?? '')
    if (!('$tc' in target)) target.$tc = (key: any) => String(key ?? '')
    if (!('$route' in target)) target.$route = { path: '/', fullPath: '/', name: 'preview', query: {}, params: {}, meta: {}, hash: '' }
    if (!('$router' in target)) target.$router = {
      push: () => Promise.resolve(),
      replace: () => Promise.resolve(),
      go: () => {},
      back: () => {},
      resolve: (loc: any) => ({ href: typeof loc === 'string' ? loc : '#' }),
    }
    if (!('$store' in target)) target.$store = {
      state: new Proxy({}, { get: (_obj, prop) => (prop === '__v_isRef' || prop === 'then' ? undefined : {}) }),
      getters: {},
      commit: () => {},
      dispatch: () => Promise.resolve(),
    }
    if (!('$bus' in target)) target.$bus = { $on: () => {}, $off: () => {}, $emit: () => {}, on: () => {}, off: () => {}, emit: () => {} }
  }
  if (vue2 && Vue?.prototype) installSafeGlobals(Vue.prototype)
  if (typeof (window as any).require !== 'function') {
    (window as any).require = (specifier: any) => {
      const clean = String(specifier || '').split('?')[0]!.split('#')[0]!.toLowerCase()
      if (/\.(png|jpe?g|gif|svg|webp|ico|bmp|avif|woff2?|ttf|eot|otf|css|scss|less|sass)$/.test(clean)) return ''
      throw new Error('沙箱不支持动态 require：' + String(specifier || ''))
    }
  }
  return {
    Vue, vue2, moduleCache,
    loader,
    async handleModule(type: string, getContentData: (binary: boolean) => Promise<string>, path: string, options: any) {
      if (type !== '.preview-vendor') return undefined
      const artifact = await getContentData(false)
      const bundle = await loader.loadModule(artifact, options)
      // 同一包的多个入口共用一份构建产物，旧的独立入口仍按原协议加载。
      const entries = bundle?.__componentHubPreviewEntries
      const request = String(path).split(/[?#]/)[0]!.replace(/^\//, '')
      if (entries && !Object.prototype.hasOwnProperty.call(entries, request)) {
        throw new Error('依赖构建产物缺少入口：' + request + '，请重新解析该组件')
      }
      const namespace = entries ? entries[request] : bundle
      if (!namespace) throw new Error('依赖构建产物没有导出模块：' + artifact)
      const module = Object.create(null)
      const addExports = (actual: any) => {
        if (!actual || (typeof actual !== 'object' && typeof actual !== 'function')) return
        for (const name of Object.keys(actual)) {
          if (name !== '__esModule' && !Object.prototype.hasOwnProperty.call(module, name)) {
            Object.defineProperty(module, name, { enumerable: true, get: () => actual[name] })
          }
        }
      }
      // Explicit ESM exports win. The backend namespace marker preserves CommonJS
      // named exports even when its default export is only an install function/plugin.
      addExports(namespace)
      addExports(namespace.__componentHubPreviewExports)
      addExports(namespace.default) // Backward compatibility with old bundles.
      if (entries && namespace.default === undefined) module.default = namespace
      Object.defineProperty(module, '__esModule', { value: true })
      return module
    },
    component(module: any) {
      if (!module || (typeof module !== 'object' && typeof module !== 'function')) throw new Error('加载器没有返回有效的 Vue 组件模块，请检查组件默认导出和运行依赖')
      const component = module.default || module
      // The Vue 2 SFC loader spreads a Vue.extend constructor into an options object.
      // Recover its props/data/methods while keeping the freshly compiled template render.
      if (vue2 && typeof component !== 'function' && component.options && typeof component.cid === 'number') {
        const options = { ...component.options, ...component }
        delete options._Ctor
        return options
      }
      return component
    },
    configure(app: any, reportError: (error: unknown) => void) {
      const config = vue2 ? Vue.config : app?.config
      if (!config) return
      config.errorHandler = reportError
      config.warnHandler = () => {}
    },
    errorMessage(error: any, file: string, phase: string, info?: string) {
      const message = error?.message || String(error)
      return `[${phase}${info ? ' / ' + info : ''}] ${file || '组件'}：${message}`.slice(0, 2000)
    },
    destroy(app: any) { if (vue2) app.$destroy(); else app.unmount() },
    create(component: any, components = {}) {
      if (vue2) {
        return new Vue({ ...component, components: { ...component.components, ...components } })
      }
      const app = Vue.createApp(component)
      if (plugin) app.use(plugin)
      installSafeGlobals(app.config?.globalProperties)
      Object.entries(components).forEach(([name, value]) => app.component(name, value))
      return app
    },
    mount(app: any, target: HTMLElement) {
      if (vue2) {
        // Vue 2 replaces its mount element; keep the stable outer root for subsequent reloads.
        const point = document.createElement('div')
        target.appendChild(point)
        app.$mount(point)
      } else app.mount(target)
    },
  }
}

export const previewRuntimePrelude = `const runtime = (${String(createRuntimeAdapter)})();`
