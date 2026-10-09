// @vitest-environment jsdom
import { createServer, type Server } from 'node:http'
import type { AddressInfo } from 'node:net'
import { readFile } from 'node:fs/promises'
import { join } from 'node:path'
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
      "import { createPinia } from 'pinia'",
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

function waitFor(check: () => boolean, timeout = 20000) {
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
        reject(new Error('等待预览渲染超时'))
      }
    }, 50)
  })
}

async function runFrame(name: string, srcdoc: string, payload: Record<string, unknown>) {
  const path = `/frame-${name}.html`
  documents.set(path, srcdoc.replace(/http:\/\/localhost:3000/g, origin))
  const dom = await JSDOM.fromURL(`${origin}${path}`, {
    runScripts: 'dangerously',
    resources: 'usable',
    pretendToBeVisual: true,
  })
  const messages: Array<Record<string, unknown>> = []
  dom.window.addEventListener('message', (event: MessageEvent) => messages.push(event.data as Record<string, unknown>))
  await waitFor(() => messages.some((item) => item.type === 'ready'))
  // 同窗口 postMessage 在 jsdom 中不会像真实 iframe 一样填充 source，显式构造父窗口消息。
  dom.window.dispatchEvent(new dom.window.MessageEvent('message', { data: payload, source: dom.window }))
  await waitFor(() => messages.some((item) => item.type === 'rendered' || item.type === 'error'))
  // 留出一个事件循环，捕获“先 error 后错误地继续 rendered”的时序回归。
  await new Promise((resolve) => setTimeout(resolve, 20))
  const result = {
    text: (dom.window.document.body.textContent ?? '').replace(/\s+/g, ' ').trim(),
    errors: messages.filter((item) => item.type === 'error').map((item) => String(item.message)),
    notes: messages.filter((item) => item.type === 'scope' || item.type === 'notes').flatMap((item) => (item.notes ?? []) as string[]),
    warnings: messages.filter((item) => item.type === 'warning').map((item) => String(item.message)),
    rendered: messages.some((item) => item.type === 'rendered'),
  }
  dom.window.close()
  return result
}

describe('preview runtimes', () => {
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
    expect(result.notes.join('|')).toContain('pinia')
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
})
