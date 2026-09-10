// @vitest-environment jsdom
import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import ElementPlus from 'element-plus'
import DynamicComponentPreview from './DynamicComponentPreview.vue'

const preview = {
  entryFile: 'src/components/Widget.vue',
  files: {
    'src/components/Widget.vue': '<template><div>组件</div></template>',
    '__preview_vendor__/lodash-es.mjs': 'export const debounce = (value) => value;',
  },
  defaultSlot: '',
  warnings: [],
}

function mountPreview() {
  return mount(DynamicComponentPreview, {
    global: { plugins: [ElementPlus] },
    props: {
      componentCode: 'Widget',
      preview,
      attributes: [{ name: 'text', description: '文案', dataType: 'string', defaultValue: '默认', optionalValues: '' }],
      events: [],
      slots: [],
    },
  })
}

/** jsdom 不会为 srcdoc 框架创建浏览上下文，这里用替身窗口验证消息协议 */
function frameHarness(wrapper: ReturnType<typeof mountPreview>) {
  const frame = wrapper.find('iframe').element as HTMLIFrameElement
  const postMessage = vi.fn()
  const fakeWindow = { postMessage }
  Object.defineProperty(frame, 'contentWindow', { configurable: true, get: () => fakeWindow })
  const source = fakeWindow as unknown as MessageEventSource
  const send = (data: Record<string, unknown>) => window.dispatchEvent(new MessageEvent('message', { data, source }))
  return {
    postMessage,
    send,
    ready: () => send({ source: 'component-hub-preview-runtime', type: 'ready' }),
    rendered: () => send({ source: 'component-hub-preview-runtime', type: 'rendered' }),
    payload: (index: number) => postMessage.mock.calls[index][0] as Record<string, unknown>,
  }
}

describe('DynamicComponentPreview', () => {
  it('sends the source package when compiling and skips it on parameter-only renders', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.postMessage).toHaveBeenCalledTimes(1)
    expect(harness.payload(0).preview).toMatchObject({ entryFile: preview.entryFile })
    expect(harness.payload(0).preview).toHaveProperty('files')
    harness.rendered()
    await nextTick()

    // 只调参数时不再重复下发可能包含服务端依赖打包产物的源码包
    const input = wrapper.find('.preview-controls input')
    expect(input.exists()).toBe(true)
    await input.setValue('改了参数')
    await nextTick()
    expect(harness.postMessage.mock.calls.length).toBeGreaterThan(1)
    const latest = harness.postMessage.mock.calls.length - 1
    expect(harness.payload(latest).preview).toBeUndefined()
    expect(harness.payload(latest).componentProps).toMatchObject({ text: '改了参数' })

    // 框架重新加载后必须重新下发源码包
    harness.ready()
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).preview).toMatchObject({ entryFile: preview.entryFile })

    wrapper.unmount()
  })

  it('reports runtime downgrades from the sandbox', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    harness.send({ source: 'component-hub-preview-runtime', type: 'scope', notes: ['lodash-es（预览沙箱未预置该依赖，相关逻辑不会生效）'] })
    await nextTick()
    expect(wrapper.find('.preview-warning').text()).toContain('运行期降级')
    expect(wrapper.text()).toContain('lodash-es')
    wrapper.unmount()
  })
})
