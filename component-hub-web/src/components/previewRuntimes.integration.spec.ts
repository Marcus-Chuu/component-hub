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
  dom.window.postMessage(payload, '*')
  await waitFor(() => messages.some((item) => item.type === 'rendered' || item.type === 'error'))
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
