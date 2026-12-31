// @vitest-environment jsdom
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { readFile, mkdtemp, mkdir, writeFile, rm } from 'node:fs/promises'
import { join, resolve } from 'node:path'
import { tmpdir } from 'node:os'
import { execFileSync } from 'node:child_process'
import { existsSync } from 'node:fs'
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { mount } from '@vue/test-utils'
import { JSDOM } from 'jsdom'
import DynamicComponentPreview from './DynamicComponentPreview.vue'
import ExampleStaticPreview from './ExampleStaticPreview.vue'

/**
 * 这组用例把两个预览组件真实生成的 srcdoc 放进独立的 jsdom 里跑一遍，
 * 覆盖 别名 / 样式 / 静态资源 / JSON / 类型导入 / 企业外部依赖 的降级路径，
 * 沙箱编译器只认 .vue/.js/.mjs/.ts，任何漏改的模块类型都会在这里暴露。
 */

const preview = {
  entryFile: 'src/components/Fancy/index.vue',
  files: {
    'src/components/Fancy/index.vue': [
      '<script setup lang="ts">',
      "import type { FancyProps } from './types'",
      "import './index.scss'",
      "import logo from './logo.svg'",
      "import { format } from '@/utils/format'",
      "import { useClick } from '@/hooks/useClick'",
      "import { debounce } from 'lodash-es'",
      'const props = defineProps<FancyProps>()',
      "const label = format(props.text) + debounce('!')",
      '</script>',
      '<template><div class="fancy"><span>{{ label }}</span><img :src="logo" alt="" /><button @click="useClick()">点子</button></div></template>',
    ].join('\n'),
    'src/components/Fancy/types.ts': 'export interface FancyProps { text: string }',
    'src/components/Fancy/index.scss': '.fancy { color: red; }',
    'src/utils/format.ts': 'export const format = (value: string) => "格式化:" + value',
    'src/hooks/useClick.ts': 'export const useClick = () => undefined',
    // 服务端 PreviewVendorBundler 产出的第三方依赖打包结果
    '__preview_vendor__/lodash-es.mjs': 'export const debounce = (value) => value;\nexport default { debounce };',
  } as Record<string, string>,
  defaultSlot: '',
  warnings: [],
}

const documents = new Map<string, string>()
let server: Server
let origin = ''

beforeAll(async () => {
  server = createServer(async (request, response) => {
    const path = (request.url ?? '/').split('?')[0]
    const frame = documents.get(path)
    if (frame !== undefined) {
      response.writeHead(200, { 'content-type': 'text/html; charset=utf-8' })
      response.end(frame)
      return
    }
    if (path.startsWith('/preview-vendor/')) {
      try {
        const body = await readFile(join(process.cwd(), 'public', path))
        response.writeHead(200, { 'content-type': path.endsWith('.css') ? 'text/css' : 'text/javascript' })
        response.end(body)
      } catch {
        response.writeHead(404)
        response.end('')
      }
      return
    }
    response.writeHead(404)
    response.end('')
  })
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve))
  origin = `http://127.0.0.1:${(server.address() as AddressInfo).port}`
})

afterAll(async () => {
  await new Promise((resolve) => server.close(resolve))
})

function waitFor(check: () => boolean, timeout = 20000, label = '预览渲染') {
  return new Promise<void>((resolve, reject) => {
    const started = Date.now()
    const timer = setInterval(() => {
      if (check()) {
        clearInterval(timer)
        resolve()
        return
      }
      if (Date.now() - started > timeout) {
        clearInterval(timer)
        reject(new Error('等待' + label + '超时'))
      }
    }, 50)
  })
}

async function runFrame(name: string, srcdoc: string, payload: Record<string, unknown>, exercise?: (dom: JSDOM, messages: Array<Record<string, unknown>>) => Promise<void>) {
  const path = `/frame-${name}.html`
  documents.set(path, srcdoc.replace(/http:\/\/localhost:3000/g, origin))
  const messages: Array<Record<string, unknown>> = []
  const dom = await JSDOM.fromURL(`${origin}${path}`, {
    runScripts: 'dangerously',
    resources: 'usable',
    pretendToBeVisual: true,
    beforeParse(window) {
      window.addEventListener('message', (event: MessageEvent) => messages.push(event.data as Record<string, unknown>))
      window.addEventListener('error', event => messages.push({ type: 'script-error', message: event.message }))
    },
  })
  try {
    await waitFor(() => messages.some((item) => item.type === 'ready' || item.type === 'script-error'), 5000, name + ' ready')
    expect(messages.filter(item => item.type === 'script-error')).toEqual([])
  // 同窗口 postMessage 在 jsdom 中不会像真实 iframe 一样填充 source，显式构造父窗口消息。
  dom.window.dispatchEvent(new dom.window.MessageEvent('message', { data: payload, source: dom.window }))
  try {
    await waitFor(() => messages.some((item) => item.type === 'rendered' || item.type === 'error'), 10000, name + ' rendered')
  } catch (error) { throw new Error(String(error) + ' messages=' + JSON.stringify(messages) + ' body=' + dom.window.document.body.textContent?.slice(0, 200)) }
  // 留出一个事件循环，捕获“先 error 后错误地继续 rendered”的时序回归。
  await new Promise((resolve) => setTimeout(resolve, 20))
  if (exercise) await exercise(dom, messages)
  const result = {
    text: (dom.window.document.body.textContent ?? '').replace(/\s+/g, ' ').trim(),
    errors: messages.filter((item) => item.type === 'error').map((item) => String(item.message)),
    notes: messages.filter((item) => item.type === 'scope' || item.type === 'notes').flatMap((item) => (item.notes ?? []) as string[]),
    warnings: messages.filter((item) => item.type === 'warning').map((item) => String(item.message)),
    rendered: messages.some((item) => item.type === 'rendered'),
  }
  return result
  } finally { dom.window.close() }
}

describe('preview runtimes', () => {
  it.each([2, 3])('renders a real upload component through a generated demo, with mock requests and overrides in Vue %s', async (major) => {
    const key = 'src/Upload.vue'
    const entry = '.component-hub-preview/' + 'b'.repeat(64) + '.vue'
    const demo = `<template><section><PreviewTarget v-bind="targetProps" v-on="targetListeners"><template #default>{{ previewSlots.default || '模拟上传' }}</template></PreviewTarget></section></template>
      <script>import PreviewTarget from '../src/Upload.vue'; export default {
        components: { PreviewTarget }, props: { previewProps: {type:Object,default:()=>({})}, previewListeners: {type:Object,default:()=>({})}, previewSlots: {type:Object,default:()=>({})} },
        data() { return { files: [{name: '演示文件.pdf'}] } },
        computed: { targetProps() { return {fileList: this.files, label:'示例参数', httpRequest:this.mockUpload, ...this.previewProps} }, targetListeners() { return {...this.previewListeners} } },
        methods: { mockUpload(request) { request.onProgress({percent:50}); setTimeout(() => request.onSuccess({mock:true}), 20); } }
      }</script>`
    const source = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      '__preview_demo__.json': JSON.stringify({ entryFile: entry, componentEntry: key, generatedBy: 'MODEL' }),
      [entry]: demo,
      [key]: `<template><section class="real-upload"><strong>仓库上传组件</strong><span>{{ fileList[0].name }} / {{ label }}</span><button @click="upload"><slot/></button><em>{{ status }}</em></section></template>
        <script>export default { props:{fileList:Array,label:String,httpRequest:Function,selection:String,modelValue:String}, model:{prop:'selection',event:'change'},
          data() { return {status:'待上传'} }, methods:{upload() {this.httpRequest({onProgress: p => {this.status = '进度' + p.percent}, onSuccess: data => {this.status='模拟上传成功';this.$emit('uploaded',data);this.$emit('${major === 2 ? 'change' : 'update:modelValue'}','已选文件')} })} } }</script>`,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'Upload', preview: source, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const payload = { source: 'component-hub-preview-host', type: 'render', renderId: 1, sourceKey: 'upload-demo-' + major,
      forceReload: true, preview: source, vueMajor: major, demoEntry: entry, demoProps: {}, demoSlots: {},
      componentProps: {fileList:[],label:'文档默认值',selection:'',modelValue:''}, slots: {}, events: ['uploaded'],
    }
    const result = await runFrame('upload-demo-' + major, srcdoc, payload, async (dom, messages) => {
      expect(dom.window.document.body.textContent).toContain('演示文件.pdf / 示例参数')
      const button = dom.window.document.querySelector('button')!
      expect(button.textContent).toBe('模拟上传')
      button.click()
      await waitFor(() => !!dom.window.document.body.textContent?.includes('模拟上传成功'))
      expect(messages.some(m => m.type === 'event' && m.name === 'uploaded' && String(m.payload).includes('mock'))).toBe(true)
      expect(messages.some(m => m.type === 'event' && m.name === (major === 2 ? 'change' : 'update:modelValue') && m.value === '已选文件')).toBe(true)
      if (major === 2) expect(messages.some(m => m.type === 'event' && m.modelProp === 'selection')).toBe(true)
      dom.window.dispatchEvent(new dom.window.MessageEvent('message', {source:dom.window, data:{...payload, renderId:2,
        forceReload:false, preview:undefined, demoProps:{fileList:[{name:'手动覆盖.txt'}],label:'参数已更新'},demoSlots:{default:'重新选择'},
      }}))
      await waitFor(() => messages.some(m => m.type === 'rendered' && m.renderId === 2))
      expect(dom.window.document.body.textContent).toContain('手动覆盖.txt / 参数已更新')
      expect(dom.window.document.querySelector('button')?.textContent).toBe('重新选择')
    })
    expect(result.errors).toEqual([])
    expect(result.text).toContain('仓库上传组件')
    expect(result.rendered).toBe(true)
  }, 60000)

  it.each([2, 3])('preserves a callable default and its named methods in Vue %s', async (major) => {
    const key = 'src/CallableApi.vue'
    const source = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      [key]: `<template><p>{{ label }}</p></template><script>import api, { get } from 'axios'; export default { data() { return { label: api() + '/' + get() } } }</script>`,
      '__preview_vendor__/axios.mjs': `function api() { return '默认函数'; } api.get = () => '具名方法'; export default api;`,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'CallableApi', preview: source, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('callable-api-' + major, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'callable-api', forceReload: true, preview: source, vueMajor: major, componentProps: {}, slots: {}, events: [],
    })
    expect(result.errors).toEqual([])
    expect(result.text).toContain('默认函数/具名方法')
  }, 60000)

  it('uses the CommonJS namespace bridge in the example runtime as well', async () => {
    const component = { entryFile: 'src/ExampleCjs.vue', files: {
      '__preview_runtime__.json': '{"vueMajor":2}',
      'src/ExampleCjs.vue': `<template><md-button /></template><script>import { Button } from 'mand-mobile'; export default { components: { [Button.name]: Button } }</script>`,
      '__preview_vendor__/mand-mobile.mjs': `import { h } from 'vue'; const Button = { name: 'MdButton', render() { return h('button', '示例 CommonJS'); } }; export const __componentHubPreviewExports = { Button, default: { install() {} } }; export default __componentHubPreviewExports.default;`,
    }, warnings: [], defaultSlot: '' }
    const exampleSource = '<template><hub-component /></template>'
    const wrapper = mount(ExampleStaticPreview, { props: { example: { title: 'CommonJS', framework: 'Vue 2', description: '', sourceCode: exampleSource }, preview: component, componentCode: 'ExampleCjs' } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('example-cjs', srcdoc, { source: 'component-hub-example-host', type: 'render', renderId: 1, vueMajor: 2,
      exampleFile: 'example.vue', exampleSource, componentEntry: component.entryFile, componentFiles: component.files, componentCode: 'ExampleCjs', entryName: 'ExampleCjs',
    })
    expect(result.errors).toEqual([])
    expect(result.warnings).toEqual([])
    expect(result.text).toContain('示例 CommonJS')
  }, 60000)

  it.each([
    { major: 2, esModule: false }, { major: 3, esModule: false },
    { major: 2, esModule: true }, { major: 3, esModule: true },
  ])('preserves named imports from real esbuild CommonJS in Vue $major, Babel interop $esModule', async ({ major, esModule }) => {
    // esbuild must run in Node's own Uint8Array realm, not jsdom's browser realm.
    const output = execFileSync(process.execPath, ['-e', `
      require('esbuild').build({
        stdin: { contents: "import * as m from 'legacy-ui'; export * from 'legacy-ui'; export const __componentHubPreviewExports = m; export default m.default !== undefined ? m.default : m;" },
        bundle: true, write: false, format: 'esm', platform: 'browser', target: 'es2020', external: ['vue'],
        plugins: [{ name: 'commonjs-fixture', setup(builder) {
          builder.onResolve({ filter: /^legacy-ui$/ }, () => ({ path: 'legacy-ui', namespace: 'fixture' }));
          builder.onLoad({ filter: /.*/, namespace: 'fixture' }, () => ({ loader: 'js', contents: ${JSON.stringify(`
          const Vue = require('vue');
          const Button = { name: 'MdButton', render() { return Vue.h('button', 'CommonJS 组件'); } };
          ${esModule ? "exports.__esModule = true; exports.Button = Button; exports.default = { install() {} };" : "module.exports = { Button };"}
          `)} }));
        } }]
      }).then(result => process.stdout.write(result.outputFiles[0].text));
    `], { encoding: 'utf8', timeout: 10000 })
    const key = 'src/CommonJsUi.vue'
    const source = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      [key]: `<template><md-button /></template><script>import { Button } from 'mand-mobile'; export default { components: { [Button.name]: Button } }</script>`,
      '__preview_vendor__/mand-mobile.mjs': output,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'CommonJsUi', preview: source, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('commonjs-ui-' + major + '-' + esModule, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'commonjs-ui', forceReload: true, preview: source, vueMajor: major, componentProps: {}, slots: {}, events: [],
    })
    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('CommonJS 组件')
  }, 60000)

  it.each([2, 3])('reports a missing named UI dependency before undefined.name can occur in Vue %s', async (major) => {
    const key = 'src/components/contact-list/checkList.vue'
    const broken = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      [key]: `<template><md-button /></template><script>import { Button } from 'mand-mobile'; export default { components: { [Button.name]: Button } }</script>`,
    }, warnings: ['仓库依赖安装失败：babel-runtime tgz 返回 404'], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'CheckList', preview: broken, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('missing-ui-' + major, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'missing-ui', forceReload: true, preview: broken, vueMajor: major, componentProps: {}, slots: {}, events: [],
    }, async dom => {
      expect(dom.window.document.getElementById('preview-root')?.textContent).toContain('预览未能启动')
    })
    expect(result.errors.join('|')).toContain('无法加载运行依赖：mand-mobile')
    expect(result.errors.join('|')).toContain('依赖加载与组件编译')
    expect(result.errors.join('|')).toContain(key)
    expect(result.errors.join('|')).not.toContain("reading 'name'")
    expect(result.notes.join('|')).toContain('mand-mobile')
    expect(result.rendered).toBe(false)
  }, 60000)

  it.each([2, 3])('renders a named UI import after its real module artifact is present in Vue %s', async (major) => {
    const key = 'src/UiButton.vue'
    const bundled = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      [key]: `<template><md-button /></template><script>import { Button } from 'mand-mobile'; export default { components: { [Button.name]: Button } }</script>`,
      '__preview_vendor__/mand-mobile.mjs': `import { h } from 'vue'; export const Button = { name: 'MdButton', render() { return h('button', '已加载组件'); } };`,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'UiButton', preview: bundled, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('bundled-ui-' + major, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'bundled-ui', forceReload: true, preview: bundled, vueMajor: major, componentProps: {}, slots: {}, events: [],
    })
    expect(result.errors).toEqual([])
    expect(result.notes).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('已加载组件')
  }, 60000)

  it.each([2, 3])('keeps a genuine undefined data error distinct from missing dependencies in Vue %s', async (major) => {
    const key = 'src/UndefinedData.vue'
    const broken = { entryFile: key, files: {
      '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
      [key]: `<template><div/></template><script>export default { created() { this.missingUser.name; } }</script>`,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'UndefinedData', preview: broken, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('undefined-data-' + major, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'undefined-data', forceReload: true, preview: broken, vueMajor: major, componentProps: {}, slots: {}, events: [],
    })
    expect(result.errors.join('|')).toContain('name')
    expect(result.errors.join('|')).toContain('组件挂载')
    expect(result.errors.join('|')).toContain(key)
    expect(result.notes).toEqual([])
    expect(result.rendered).toBe(false)
  }, 60000)

  it('captures Vue 2 example initialization errors before mounting the root instance', async () => {
    const source = `<template><div/></template><script>export default { created() { this.missingUser.name; } }</script>`
    const wrapper = mount(ExampleStaticPreview, { props: { example: { title: '错误上下文', framework: 'Vue 2', description: '', sourceCode: source }, componentCode: 'ErrorExample' } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('example-created-error', srcdoc, { source: 'component-hub-example-host', type: 'render', renderId: 1, vueMajor: 2,
      exampleFile: 'example.vue', exampleSource: source, componentEntry: '', componentFiles: {}, componentCode: 'ErrorExample',
    })
    expect(result.errors.join('|')).toContain('示例初始化')
    expect(result.errors.join('|')).toContain('name')
    expect(result.rendered).toBe(false)
  }, 60000)

  it.runIf(existsSync(resolve('../component-hub-server/config/preview-style-tools/node_modules/sass'))).each([2, 3])('renders actual server-compiled scoped Sass CSS in Vue %s without downgrading', async (major) => {
    const repository = await mkdtemp(join(tmpdir(), 'hub-style-frame-'))
    try {
      await mkdir(join(repository, 'src/theme'), { recursive: true })
      await writeFile(join(repository, 'src/theme/_tokens.scss'), '$brand: rgb(12, 34, 56);')
      const key = 'src/checkList.vue'
      const source = `<template><div class="check-list"><span class="row">编译后的联系人</span></div></template><style lang="scss" scoped>@use '@theme/tokens' as *;.check-list {color:$brand;.row {padding:2px;}}</style>`
      const output = execFileSync(process.execPath, [resolve('../component-hub-server/src/main/resources/preview/style-compiler.cjs')], {
        input: JSON.stringify({ repository, toolDirectory: resolve('../component-hub-server/config/preview-style-tools'),
          aliases: { '@theme': 'src/theme' }, additionalData: {}, maxBytes: 4 * 1024 * 1024,
          jobs: [{ key, source, packageDirectory: repository }],
        }), encoding: 'utf8', timeout: 10000,
      })
      const compiled = JSON.parse(output)
      expect(compiled.warnings).toEqual([])
      const preview = { entryFile: key, files: { ...compiled.files, '__preview_runtime__.json': JSON.stringify({ vueMajor: major }) }, warnings: [], defaultSlot: '' }
      const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'CheckList', preview, attributes: [], events: [], slots: [] } })
      const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
      wrapper.unmount()
      const result = await runFrame('compiled-sass-' + major, srcdoc, { source: 'component-hub-preview-host', type: 'render', renderId: 1,
        sourceKey: 'compiled', forceReload: true, preview, vueMajor: major, componentProps: {}, slots: {}, events: [],
      }, async dom => {
        const node = dom.window.document.querySelector('.check-list') as Element
        expect(dom.window.getComputedStyle(node).color).toBe('rgb(12, 34, 56)')
        expect(dom.window.getComputedStyle(node.querySelector('.row')!).padding).toBe('2px')
        expect([...node.attributes].some(attribute => attribute.name.startsWith('data-v-'))).toBe(true)
      })
      expect(result.errors).toEqual([])
      expect(result.notes).toEqual([])
      expect(result.rendered).toBe(true)
    } finally { await rm(repository, { recursive: true, force: true }) }
  }, 60000)

  it.each([2, 3])('keeps a Vue %s legacy SCSS style from causing renderSync failures', async (major) => {
    const stylesPreview = {
      entryFile: 'src/components/contact-list/checkList.vue',
      files: {
        '__preview_runtime__.json': JSON.stringify({ vueMajor: major }),
        'src/components/contact-list/checkList.vue': `<template><div class="check-list">联系人列表</div></template><script>export default { name: 'CheckList' }</script><style lang="scss" scoped>$brand: red; .check-list { color: $brand; .row { margin: 2px; } }</style><style>.check-list { padding: 3px; }</style>`,
      }, defaultSlot: '', warnings: [],
    }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'CheckList', preview: stylesPreview, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('legacy-scss-' + major, srcdoc, {
      source: 'component-hub-preview-host', type: 'render', renderId: 1, sourceKey: 'scss', forceReload: true,
      preview: stylesPreview, vueMajor: major, componentProps: {}, slots: {}, events: [],
    }, async dom => {
      expect([...dom.window.document.querySelectorAll('style')].some(style => style.textContent?.includes('padding: 3px'))).toBe(true)
      expect([...dom.window.document.querySelectorAll('style')].some(style => style.textContent?.includes('$brand'))).toBe(false)
    })
    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('联系人列表')
    expect(result.notes.join('|')).toContain('style lang="scss"')
    expect(result.notes.join('|')).toContain('已跳过')
  }, 60000)

  it('keeps uncompiled Less in a Vue 2 example from blocking its template', async () => {
    const source = '<template><div>旧工程示例</div></template><style lang="less">@tone:red;.example{color:@tone;}</style>'
    const wrapper = mount(ExampleStaticPreview, { props: { example: { title: '样式', framework: 'Vue 2', description: '', sourceCode: source }, componentCode: 'CheckList' } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('legacy-less-example', srcdoc, { source: 'component-hub-example-host', type: 'render', renderId: 1, vueMajor: 2,
      exampleFile: 'example.vue', exampleSource: source, componentCode: 'CheckList', componentEntry: '', componentFiles: {},
    })
    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.notes.join('|')).toContain('less')
  }, 60000)

  const vue2Preview = {
    entryFile: 'src/LegacyBox.vue',
    files: {
      '__preview_runtime__.json': '{"vueMajor":2,"vueVersion":"^2.6.14"}',
      'src/LegacyBox.vue': `<template><section class="legacy"><el-button class="counter" @click="count++">{{text}}:{{count}}</el-button><button class="model" @click="$emit('input', '新值')">{{value}}</button><slot/><slot name="footer" :count="count"/></section></template>
<script>import Vue from 'vue'; import Button from 'element-ui/lib/button'; import 'element-ui/lib/theme-chalk/button.css'; export default Vue.extend({ components: { ElButton: Button }, props: ['text', 'value'], data() { return { count: 0 } } });</script>`,
    } as Record<string, string>, defaultSlot: '', warnings: [],
  }

  it('uses Vue 2.7 composition APIs and shared enterprise subpaths in a Vue 2 dialog', async () => {
    const key = 'src/composition/dialogAdd.vue'
    const bundle = execFileSync(process.execPath, ['-e', `
      require('esbuild').build({
        stdin: { contents: "import * as entry0 from 'cmtter/utils/composition'; import * as entry1 from 'cmtter/utils/numberFormater'; export const __componentHubPreviewEntries = { ['cmtter/utils/composition']: entry0, ['cmtter/utils/numberFormater']: entry1 };" },
        bundle: true, write: false, format: 'esm', target: 'es2020', minify: true, external: ['@vue/composition-api'],
        plugins: [{ name: 'dialog-fixture', setup(builder) {
          builder.onResolve({ filter: /^cmtter/ }, args => ({ path: args.path, namespace: 'fixture' }))
          builder.onLoad({ filter: /composition$/ }, () => ({ contents: "import { ref } from '@vue/composition-api'; export const useCount = () => ref(1)" }))
          builder.onLoad({ filter: /numberFormater$/ }, () => ({ contents: "module.exports = n => '数量' + n" }))
        } }],
      }).then(result => process.stdout.write(result.outputFiles[0].text))
    `], { encoding: 'utf8', timeout: 10000 })
    const source = { entryFile: key, files: {
      '__preview_runtime__.json': '{"vueMajor":2,"vueVersion":"^2.6.14"}',
      [key]: `<template><button class="dialog-count" @click="increase">{{label}}</button></template>
        <script>
          import Vue from 'vue'
          import CompositionApi, { defineComponent, computed, onMounted } from '@vue/composition-api'
          import { useCount } from 'cmtter/utils/composition'
          import format from 'cmtter/utils/numberFormater'
          Vue.use(CompositionApi)
          export default defineComponent({
            setup() {
              const count = useCount()
              onMounted(() => count.value++)
              return { label: computed(() => format(count.value)), increase: () => count.value++ }
            }
          })
        </script>`,
      '__preview_vendor__/cmtter.mjs': bundle,
    }, warnings: [], defaultSlot: '' }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'DialogAdd', preview: source, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('vue2-dialog-add', srcdoc, {
      source: 'component-hub-preview-host', type: 'render', renderId: 1, sourceKey: 'dialog-add',
      forceReload: true, preview: source, vueMajor: 2, componentProps: {}, slots: {}, events: [],
    }, async dom => {
      const button = dom.window.document.querySelector<HTMLButtonElement>('.dialog-count')
      expect(button?.textContent).toBe('数量2')
      button?.click()
      await waitFor(() => button?.textContent === '数量3', 3000, 'Vue 2 组合式 API 响应式更新')
    })
    expect(result.errors).toEqual([])
    expect(result.warnings).toEqual([])
    expect(result.rendered).toBe(true)
  }, 60000)

  it('runs Vue 2 Options API, Element UI, slots, input and updates without resetting state', async () => {
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'LegacyBox', preview: vue2Preview, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    expect(srcdoc).toContain('/preview-vendor/vue2-sfc-loader.js')
    expect(srcdoc).not.toContain('/preview-vendor/element-plus.min.js')
    wrapper.unmount()
    const payload = {
      source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'legacy', forceReload: true, preview: vue2Preview, vueMajor: 2,
      componentProps: { text: '旧工程', value: '初值' }, slots: { default: '默认插槽', footer: '尾部插槽' }, events: [],
    }
    const result = await runFrame('vue2-component', srcdoc, payload, async (dom, messages) => {
      const button = dom.window.document.querySelector('.counter') as HTMLButtonElement
      expect(button.className).toContain('el-button')
      expect(dom.window.document.querySelector('link')?.href).toContain('element-ui.css')
      button.click()
      await waitFor(() => button.textContent?.includes(':1') ?? false, 3000, 'Vue2 点击计数 ' + button.textContent)
      ;(dom.window.document.querySelector('.model') as HTMLButtonElement).click()
      await waitFor(() => messages.some(item => item.type === 'event'), 3000, 'Vue2 input 事件')
      expect(messages.find(item => item.type === 'event')).toMatchObject({ name: 'input', modelProp: 'value', value: '新值' })
      dom.window.dispatchEvent(new dom.window.MessageEvent('message', { source: dom.window, data: {
        ...payload, renderId: 2, forceReload: false, preview: undefined, componentProps: { text: '参数更新', value: '新值' },
      } }))
      await waitFor(() => messages.some(item => item.type === 'rendered' && item.renderId === 2), 3000, 'Vue2 参数更新 ' + JSON.stringify(messages))
      expect(dom.window.document.querySelector('.counter')).toBe(button)
      expect(button.textContent).toContain('参数更新:1')
    })
    expect(result.errors).toEqual([])
    expect(result.text).toContain('默认插槽尾部插槽')
  }, 60000)

  it('runs Vue 2 examples with v-model, scoped slots and globally registered source components', async () => {
    const wrapper = mount(ExampleStaticPreview, { props: {
      example: { title: '旧工程', framework: 'Vue 2', description: '', sourceCode: '<legacy-box />' },
      componentCode: 'LegacyBox', preview: vue2Preview,
    } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const result = await runFrame('vue2-example', srcdoc, {
      source: 'component-hub-example-host', type: 'render', renderId: 1, vueMajor: 2,
      exampleFile: 'example.vue', componentCode: 'LegacyBox', entryName: 'LegacyBox',
      componentEntry: vue2Preview.entryFile, componentFiles: vue2Preview.files,
      exampleSource: `<template><div><legacy-box text="示例" v-model="value"><template slot="footer" slot-scope="scope">计数:{{scope.count}}</template></legacy-box><p class="result">{{value}}</p></div></template><script>export default { data() { return { value: '示例值' } } }</script>`,
    }, async (dom) => {
      ;(dom.window.document.querySelector('.model') as HTMLButtonElement).click()
      await waitFor(() => dom.window.document.querySelector('.result')?.textContent === '新值', 3000, 'Vue2 示例 v-model')
      ;(dom.window.document.querySelector('.counter') as HTMLButtonElement).click()
      await waitFor(() => dom.window.document.body.textContent?.includes('计数:1') ?? false, 3000, 'Vue2 示例作用域插槽')
    })
    expect(result.errors).toEqual([])
    expect(result.warnings).toEqual([])
    expect(result.rendered).toBe(true)
  }, 60000)

  it('captures Vue 2 custom model and .sync events and can force a clean reload', async () => {
    const custom = { ...vue2Preview, files: {
      '__preview_runtime__.json': '{"vueMajor":2}',
      [vue2Preview.entryFile]: `<template><div><button class="custom" @click="$emit('change', !checked)">{{checked}}</button><button class="sync" @click="$emit('update:label', '同步值')">{{label}}</button></div></template><script>export default { model: { prop: 'checked', event: 'change' }, props: ['checked', 'label'] }</script>`,
    } }
    const wrapper = mount(DynamicComponentPreview, { props: { componentCode: 'Custom', preview: custom, attributes: [], events: [], slots: [] } })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    const payload = { source: 'component-hub-preview-host', type: 'render', renderId: 1, sourceKey: 'custom', forceReload: true, vueMajor: 2,
      preview: custom, componentProps: { checked: false, label: '原值' }, slots: {}, events: [] }
    const result = await runFrame('vue2-custom', srcdoc, payload, async (dom, messages) => {
      const button = dom.window.document.querySelector('.custom') as HTMLButtonElement
      button.click()
      ;(dom.window.document.querySelector('.sync') as HTMLButtonElement).click()
      await waitFor(() => messages.filter(item => item.type === 'event').length === 2)
      expect(messages.filter(item => item.type === 'event')).toEqual(expect.arrayContaining([
        expect.objectContaining({ name: 'change', modelProp: 'checked', value: true }),
        expect.objectContaining({ name: 'update:label', value: '同步值' }),
      ]))
      dom.window.dispatchEvent(new dom.window.MessageEvent('message', { source: dom.window, data: { ...payload, renderId: 2 } }))
      await waitFor(() => messages.some(item => item.type === 'rendered' && item.renderId === 2))
      expect(dom.window.document.querySelector('.custom')).not.toBe(button)
      expect(dom.window.document.querySelectorAll('.custom')).toHaveLength(1)
    })
    expect(result.errors).toEqual([])
  }, 60000)

  it('renders the component preview with alias, style, asset and external deps', async () => {
    const wrapper = mount(DynamicComponentPreview, {
      props: {
        componentCode: 'FancyBox',
        preview,
        attributes: [{ name: 'text', description: '文案', dataType: 'string', defaultValue: '你好', optionalValues: '' }],
        events: [],
        slots: [],
      },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('component', srcdoc, {
      source: 'component-hub-preview-host',
      type: 'render',
      sourceKey: 'integration-key',
      forceReload: true,
      preview,
      componentProps: { text: '你好' },
      slots: {},
      events: [],
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    // 服务端打包进预览包的第三方依赖真正参与了渲染
    expect(result.text).toContain('格式化:你好!')
    expect(result.text).toContain('点子')
    // 没能打包的依赖仍然降级并如实提示
    expect(result.notes.join('|')).not.toContain('pinia')
    expect(result.notes.join('|')).not.toContain('lodash-es')
    expect(result.notes.join('|')).toContain('index.scss')
  }, 60000)

  it('updates props without remounting the stateful component', async () => {
    const statefulPreview = {
      entryFile: 'src/Stateful.vue',
      files: {
        'src/Stateful.vue': [
          '<script setup>',
          "import { ref } from 'vue'",
          "defineProps({ label: { type: String, default: '' } })",
          'const count = ref(0)',
          '</script>',
          '<template><button @click="count++">{{ label }}:{{ count }}</button></template>',
        ].join('\n'),
      },
      defaultSlot: '',
      warnings: [],
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'Stateful', preview: statefulPreview, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const path = '/frame-stateful.html'
    documents.set(path, srcdoc.replace(/http:\/\/localhost:3000/g, origin))
    const dom = await JSDOM.fromURL(`${origin}${path}`, {
      runScripts: 'dangerously', resources: 'usable', pretendToBeVisual: true,
    })
    const messages: Array<Record<string, unknown>> = []
    dom.window.addEventListener('message', (event: MessageEvent) => messages.push(event.data as Record<string, unknown>))
    await waitFor(() => messages.some((item) => item.type === 'ready'))

    const dispatch = (data: Record<string, unknown>) => dom.window.dispatchEvent(
      new dom.window.MessageEvent('message', { data, source: dom.window }),
    )
    dispatch({
      source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'stateful-v1', forceReload: true, preview: statefulPreview,
      componentProps: { label: '首次' }, slots: {}, events: [],
    })
    await waitFor(() => messages.some((item) => item.type === 'rendered' && item.renderId === 1))
    const button = dom.window.document.querySelector('button') as HTMLButtonElement
    button.click()
    await waitFor(() => button.textContent?.includes('首次:1') === true)

    dispatch({
      source: 'component-hub-preview-host', type: 'render', renderId: 2,
      sourceKey: 'stateful-v1', forceReload: false,
      componentProps: { label: '更新' }, slots: {}, events: [],
    })
    await waitFor(() => messages.some((item) => item.type === 'rendered' && item.renderId === 2))
    expect(button.textContent).toContain('更新:1')
    dom.window.close()
  }, 60000)

  it('does not report success after a runtime compilation error', async () => {
    const broken = {
      entryFile: 'src/Broken.vue',
      files: { 'src/Broken.vue': '<script setup>throw new Error("预览失败")</script><template><div /></template>' },
      defaultSlot: '',
      warnings: [],
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'Broken', preview: broken, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('runtime-error', srcdoc, {
      source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'broken-v1', forceReload: true, preview: broken,
      componentProps: {}, slots: {}, events: [],
    })

    expect(result.errors.join('|')).toContain('预览失败')
    expect(result.rendered).toBe(false)
  }, 60000)

  it('renders an example that uses element plus and the documented component', async () => {
    const wrapper = mount(ExampleStaticPreview, {
      props: {
        example: { id: 1, title: '基础用法', framework: 'Vue', description: '', sourceCode: '<fancy-box text="框" />', sortNo: 1 },
        componentCode: 'FancyBox',
        preview,
      },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('example', srcdoc, {
      source: 'component-hub-example-host',
      type: 'render',
      exampleFile: 'example-1.vue',
      exampleSource: '<template><div><el-button type="primary">提交</el-button><fancy-box text="框" /></div></template>',
      componentCode: 'FancyBox',
      entryName: 'Fancy',
      componentEntry: preview.entryFile,
      componentFiles: preview.files,
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('提交')
    expect(result.text).toContain('格式化:框')
  }, 60000)

  it('renders an example that imports the component through a sibling relative path', async () => {
    // 示例注入在沙箱根目录，./HubButton.vue 会被 loader 解析成裸文件名：
    // 必须仍能取到仓库内文件，而不是被当成“沙箱未预置的企业依赖”替换成空壳
    const buttonPreview = {
      entryFile: 'src/components/HubButton.vue',
      files: {
        'src/components/HubButton.vue': [
          '<script setup>',
          "defineProps({ label: { type: String, default: '' } })",
          '</script>',
          '<template><button class="hub-button">{{ label }}</button></template>',
        ].join('\n'),
      },
      defaultSlot: '',
      warnings: [],
    }
    const exampleSource = [
      '<script setup lang="ts">',
      "import HubButton from './HubButton.vue'",
      '</script>',
      '<template><HubButton label="提交申请" /></template>',
    ].join('\n')
    const wrapper = mount(ExampleStaticPreview, {
      props: {
        example: { id: 1, title: '基础用法', framework: 'Vue', description: '', sourceCode: exampleSource, sortNo: 1 },
        componentCode: 'HubButton2',
        preview: buttonPreview,
      },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('sibling-import', srcdoc, {
      source: 'component-hub-example-host',
      type: 'render',
      exampleFile: 'example-1.vue',
      exampleSource,
      componentCode: 'HubButton2',
      entryName: 'HubButton',
      componentEntry: buttonPreview.entryFile,
      componentFiles: buttonPreview.files,
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('提交申请')
    expect(result.notes.join('|')).not.toContain('未预置该依赖')
    expect(result.warnings.join('|')).not.toContain('未预置该依赖')
  }, 60000)

  it('renders a component whose template uses TypeScript assertions', async () => {
    // 仓库里的 UserTable 在模板表达式里用了 `row as UserRecord`：
    // 沙箱模板编译器拿不到 expressionPlugins，不处理就会 Unexpected token 直接失败
    const assertionPreview = {
      entryFile: 'src/components/UserTable/index.vue',
      files: {
        'src/components/UserTable/index.vue': [
          '<script setup lang="ts">',
          'interface UserRecord { id: number; name: string }',
          'const props = defineProps<{ rows: UserRecord[] }>()',
          "const emit = defineEmits<{ edit: [row: UserRecord] }>()",
          '</script>',
          '<template>',
          '  <ul>',
          '    <li v-for="row in props.rows" :key="row.id">',
          '      <span :title="(row as UserRecord).name">{{ row.name }}</span>',
          '      <button type="button" @click="emit(\'edit\', row as UserRecord)">查看</button>',
          '    </li>',
          '  </ul>',
          '</template>',
        ].join('\n'),
      } as Record<string, string>,
      defaultSlot: '',
      warnings: [],
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: {
        componentCode: 'UserTable',
        preview: assertionPreview,
        attributes: [{ name: 'rows', description: '', dataType: 'array', defaultValue: '[{"id":1,"name":"陈晨"}]', optionalValues: '' }],
        events: [{ name: 'edit', description: '', callbackParams: 'row: UserRecord', triggerTiming: '', returnType: 'void' }],
        slots: [],
      },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('template-assertion', srcdoc, {
      source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'assertion-v1', forceReload: true, preview: assertionPreview,
      componentProps: { rows: [{ id: 1, name: '陈晨' }] }, slots: {}, events: ['edit'],
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('陈晨')
    expect(result.text).toContain('查看')
  }, 60000)

  it('sizes the preview frame from the content height reported by the sandbox', async () => {
    // jsdom 没有布局（scrollHeight 恒为 0），这里只验证宿主侧：收到内容高度后外框按内容自适应
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'FancyBox', preview, attributes: [], events: [], slots: [] },
    })
    const frame = wrapper.find('iframe').element as HTMLIFrameElement
    expect(wrapper.find('.preview-frame-shell').attributes('style')).toContain('380px')
    window.dispatchEvent(new MessageEvent('message', {
      data: { source: 'component-hub-preview-runtime', type: 'resize', renderId: 0, height: 720 },
      source: frame.contentWindow as Window,
    }))
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.preview-frame-shell').attributes('style')).toContain('720px')
    // 极端高度要收敛在上限内，超出部分交给框内滚动
    window.dispatchEvent(new MessageEvent('message', {
      data: { source: 'component-hub-preview-runtime', type: 'resize', renderId: 0, height: 5000 },
      source: frame.contentWindow as Window,
    }))
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.preview-frame-shell').attributes('style')).toContain('1200px')
    wrapper.unmount()
  })

  it('centers the component without hiding horizontal overflow', async () => {
    // flex 居中在内容比容器宽时会把左侧溢出裁掉且滚不回去，必须用 auto margin 居中
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'FancyBox', preview, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()
    expect(srcdoc).toContain('#preview-root{width:100%;display:flex;align-items:center;justify-content:flex-start}')
    expect(srcdoc).toContain('#preview-root>*{margin:0 auto}')
    expect(srcdoc).not.toContain('#preview-root{display:flex;align-items:center;justify-content:center}')
  })

  it('provides the Node globals that component sources and dependencies expect', async () => {
    // axios、element-ui 这类依赖会读 process.env.NODE_ENV，沙箱缺 process 会直接 process is not defined
    const nodeGlobalPreview = {
      entryFile: 'src/components/EnvBadge/index.vue',
      files: {
        'src/components/EnvBadge/index.vue': [
          '<script setup lang="ts">',
          "const mode = process.env.NODE_ENV === 'production' ? '生产' : '开发'",
          "const hasGlobal = typeof global !== 'undefined' ? '有 global' : '无 global'",
          '</script>',
          '<template><p>{{ mode }} / {{ hasGlobal }}</p></template>',
        ].join('\n'),
      } as Record<string, string>,
      defaultSlot: '',
      warnings: [],
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'EnvBadge', preview: nodeGlobalPreview, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('node-globals', srcdoc, {
      source: 'component-hub-preview-host', type: 'render', renderId: 1,
      sourceKey: 'env-v1', forceReload: true, preview: nodeGlobalPreview,
      componentProps: {}, slots: {}, events: [],
    })

    expect(result.errors).toEqual([])
    expect(result.text).toContain('生产 / 有 global')
  }, 60000)

  it('explains why the component body itself could not render', async () => {
    // 预览包缺了本地关联文件（旧版盲扫包就是这样）：必须说清缺哪个文件，而不是笼统地说“没有预览源码包”
    const broken = { ...preview, files: { [preview.entryFile]: preview.files[preview.entryFile] } }
    const wrapper = mount(ExampleStaticPreview, {
      props: {
        example: { id: 1, title: '基础用法', framework: 'Vue', description: '', sourceCode: '<fancy-box text="框" />', sortNo: 1 },
        componentCode: 'FancyBox',
        preview: broken,
      },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('broken-package', srcdoc, {
      source: 'component-hub-example-host',
      type: 'render',
      exampleFile: 'example-1.vue',
      exampleSource: '<template><fancy-box text="框" /></template>',
      componentCode: 'FancyBox',
      entryName: 'Fancy',
      componentEntry: preview.entryFile,
      componentFiles: broken.files,
    })

    expect(result.warnings.join('|')).toContain('组件本体未能加载')
    // 真正原因必须说出来：缺的是哪个本地文件
    expect(result.warnings.join('|')).toContain('没有关联文件')
    expect(result.warnings.join('|')).toContain('utils/format')
    // 样式缺失不该让组件整体失败
    expect(result.warnings.join('|')).not.toContain('index.scss')
    expect(result.rendered).toBe(true)
  }, 60000)

  it('continues rendering Vue 2 components that emit non-fatal template warnings like ignored text between v-if and v-else', async () => {
    const key = 'src/components/ImageGallery/ImageGallery.vue'
    const gallery = {
      entryFile: key,
      files: {
        '__preview_runtime__.json': JSON.stringify({ vueMajor: 2 }),
        [key]: [
          '<template>',
          '  <div class="image-gallery">',
          '    <div v-if="title">{{ title }}</div>',
          '    占位符',
          '    <div v-else>默认空图库</div>',
          '  </div>',
          '</template>',
          '<script>export default { props: { title: { type: String, default: "" } } }</script>',
        ].join('\n'),
      },
      warnings: [],
      defaultSlot: '',
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'ImageGallery', preview: gallery, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('vue2-nonfatal-warning', srcdoc, {
      source: 'component-hub-preview-host',
      type: 'render',
      renderId: 1,
      sourceKey: 'gallery-v1',
      forceReload: true,
      preview: gallery,
      vueMajor: 2,
      componentProps: { title: '' },
      slots: {},
      events: [],
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('默认空图库')
  }, 60000)

  it('provides safe Vue 2 sandbox fallbacks for $t, $route, $store and asset require', async () => {
    const key = 'src/components/EnterpriseBanner.vue'
    const banner = {
      entryFile: key,
      files: {
        '__preview_runtime__.json': JSON.stringify({ vueMajor: 2 }),
        [key]: [
          '<template>',
          '  <div class="banner">',
          '    <span>{{ $t("banner.title") }}</span>',
          '    <span>{{ $route.path }}</span>',
          '    <img :src="fallbackIcon" alt="icon" />',
          '  </div>',
          '</template>',
          '<script>export default { computed: { fallbackIcon() { return require("@/assets/empty.png") }, hasStore() { return Boolean(this.$store && this.$store.state) } } }</script>',
        ].join('\n'),
      },
      warnings: [],
      defaultSlot: '',
    }
    const wrapper = mount(DynamicComponentPreview, {
      props: { componentCode: 'EnterpriseBanner', preview: banner, attributes: [], events: [], slots: [] },
    })
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    wrapper.unmount()

    const result = await runFrame('vue2-enterprise-globals', srcdoc, {
      source: 'component-hub-preview-host',
      type: 'render',
      renderId: 1,
      sourceKey: 'banner-v1',
      forceReload: true,
      preview: banner,
      vueMajor: 2,
      componentProps: {},
      slots: {},
      events: [],
    })

    expect(result.errors).toEqual([])
    expect(result.rendered).toBe(true)
    expect(result.text).toContain('banner.title')
    expect(result.text).toContain('/')
  }, 60000)
})
