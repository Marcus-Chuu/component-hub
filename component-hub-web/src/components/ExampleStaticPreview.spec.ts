// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import ExampleStaticPreview from './ExampleStaticPreview.vue'

const preview = {
  entryFile: 'src/components/Button.vue',
  files: { 'src/components/Button.vue': '<template><button>组件本体</button></template>' },
  defaultSlot: '按钮',
  warnings: [],
}

function sampleExample(overrides: Record<string, unknown> = {}) {
  return {
    id: 1,
    title: '基础用法',
    framework: 'Vue',
    description: '最简用法',
    sourceCode: '<t-button type="primary">提交</t-button>',
    sortNo: 1,
    ...overrides,
  }
}

type Wrapper = ReturnType<typeof mount>

function mountPreview(exampleOverrides: Record<string, unknown> = {}) {
  return mount(ExampleStaticPreview, {
    props: { example: sampleExample(exampleOverrides), componentCode: 'TButton', preview },
  })
}

/** jsdom 不会为 srcdoc 框架创建浏览上下文，这里用替身窗口验证消息协议 */
function frameHarness(wrapper: Wrapper) {
  const frame = wrapper.find('iframe').element as HTMLIFrameElement
  const postMessage = vi.fn()
  const fakeWindow = { postMessage }
  Object.defineProperty(frame, 'contentWindow', { configurable: true, get: () => fakeWindow })
  const source = fakeWindow as unknown as MessageEventSource
  const send = (data: Record<string, unknown>) => window.dispatchEvent(new MessageEvent('message', { data, source }))
  return {
    postMessage,
    send,
    ready: () => send({ source: 'component-hub-example-runtime', type: 'ready' }),
    payload: (index: number) => postMessage.mock.calls[index][0] as Record<string, unknown>,
  }
}

describe('ExampleStaticPreview', () => {
  it('uses Vue 2 for standalone examples and replaces the frame on framework changes', async () => {
    const wrapper = mountPreview({ framework: 'Vue 2' })
    const oldFrame = wrapper.find('iframe').element
    expect(wrapper.find('iframe').attributes('srcdoc')).toContain('/preview-vendor/element-ui.js')
    const harness = frameHarness(wrapper)
    harness.ready()
    await wrapper.setProps({ example: sampleExample({ framework: 'Vue 3' }) })
    expect(wrapper.find('iframe').element).not.toBe(oldFrame)
    expect(wrapper.find('iframe').attributes('srcdoc')).toContain('/preview-vendor/element-plus.min.js')
    expect(harness.postMessage).toHaveBeenCalledTimes(1)
    wrapper.unmount()
  })

  it('repository metadata takes precedence over an unversioned example label', () => {
    const wrapper = mount(ExampleStaticPreview, { props: {
      componentCode: 'Button', example: sampleExample(),
      preview: { ...preview, files: { ...preview.files, '__preview_runtime__.json': '{"vueMajor":2}' } },
    } })
    expect(wrapper.find('iframe').attributes('srcdoc')).toContain('/preview-vendor/vue2-sfc-loader.js')
    wrapper.unmount()
  })
  it('renders a sandboxed frame with the vendored runtime', () => {
    const wrapper = mountPreview()
    const srcdoc = wrapper.find('iframe').attributes('srcdoc') ?? ''
    expect(wrapper.find('iframe').attributes('sandbox')).toBe('allow-scripts')
    expect(srcdoc).toContain("default-src 'none'")
    expect(srcdoc).toContain('/preview-vendor/vue3-sfc-loader.js')
    wrapper.unmount()
  })

  it('sends the entered example source instead of hardcoded demo markup', () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.postMessage).toHaveBeenCalledTimes(1)
    const payload = harness.postMessage.mock.calls[0][0] as Record<string, unknown>
    expect(payload.source).toBe('component-hub-example-host')
    expect(payload.type).toBe('render')
    expect(payload.componentCode).toBe('TButton')
    expect(payload.entryName).toBe('Button')
    expect(payload.componentEntry).toBe('src/components/Button.vue')
    expect(payload.componentFiles).toEqual(preview.files)
    expect(String(payload.exampleFile)).toMatch(/^example-\d+\.vue$/)
    expect(payload.exampleSource).toBe('<template>\n<t-button type="primary">提交</t-button>\n</template>')
    wrapper.unmount()
  })

  it('keeps a full SFC untouched and clears the loading overlay once rendered', async () => {
    const source = '<template><div>A</div></template>\n<script setup>const a = 1</script>'
    const wrapper = mountPreview({ sourceCode: source })
    const harness = frameHarness(wrapper)
    harness.ready()
    expect((harness.postMessage.mock.calls[0][0] as Record<string, unknown>).exampleSource).toBe(source)
    expect(wrapper.find('.example-overlay').exists()).toBe(true)
    harness.send({ source: 'component-hub-example-runtime', type: 'rendered', renderId: harness.payload(0).renderId })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.example-overlay').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows a fallback note for frameworks without a bundled runtime', () => {
    const wrapper = mountPreview({ framework: 'React', sourceCode: 'export default function App() { return null }' })
    expect(wrapper.find('iframe').exists()).toBe(false)
    expect(wrapper.find('.example-unsupported').text()).toContain('React')
    wrapper.unmount()
  })

  it('falls back to the source note when a Vue example has no renderable template', async () => {
    const wrapper = mountPreview({ sourceCode: 'const answer = 42' })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('iframe').exists()).toBe(false)
    expect(wrapper.find('.example-unsupported').text()).toContain('没有可直接运行的前端模板')
    wrapper.unmount()
  })

  it('surfaces runtime errors and clamps the reported frame height', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    const renderId = harness.payload(0).renderId
    harness.send({ source: 'component-hub-example-runtime', type: 'error', renderId, message: '缺少关联文件：src/x.vue' })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.example-overlay.error').text()).toContain('缺少关联文件')
    harness.send({ source: 'component-hub-example-runtime', type: 'resize', renderId, height: 4000 })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('iframe').attributes('style')).toContain('height: 520px')
    wrapper.unmount()
  })

  it('ignores messages coming from other frames', () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    window.dispatchEvent(new MessageEvent('message', {
      data: { source: 'component-hub-example-runtime', type: 'ready' },
      source: window as unknown as MessageEventSource,
    }))
    expect(harness.postMessage).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('recovers when unsupported source is replaced by a runnable Vue template', async () => {
    const wrapper = mountPreview({ sourceCode: 'const answer = 42' })
    expect(wrapper.find('iframe').exists()).toBe(false)

    await wrapper.setProps({ example: sampleExample({ sourceCode: '<div>恢复预览</div>' }) })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('iframe').exists()).toBe(true)

    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.postMessage).toHaveBeenCalledTimes(1)
    expect(harness.payload(0).exampleSource).toContain('恢复预览')
    wrapper.unmount()
  })

  it('ignores stale render responses', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    const firstId = Number(harness.payload(0).renderId)

    await wrapper.setProps({ example: sampleExample({ sourceCode: '<div>第二次</div>' }) })
    const latestId = Number(harness.payload(1).renderId)
    harness.send({ source: 'component-hub-example-runtime', type: 'error', renderId: firstId, message: '旧错误' })
    await wrapper.vm.$nextTick()
    expect(wrapper.text()).not.toContain('旧错误')

    harness.send({ source: 'component-hub-example-runtime', type: 'rendered', renderId: latestId })
    await wrapper.vm.$nextTick()
    expect(wrapper.find('.example-overlay').exists()).toBe(false)
    wrapper.unmount()
  })
})
