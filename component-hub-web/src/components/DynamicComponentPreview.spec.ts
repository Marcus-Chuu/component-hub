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
    rendered: (renderId = Number((postMessage.mock.calls.at(-1)?.[0] as Record<string, unknown>)?.renderId)) =>
      send({ source: 'component-hub-preview-runtime', type: 'rendered', renderId }),
    error: (renderId: number, message: string) =>
      send({ source: 'component-hub-preview-runtime', type: 'error', renderId, message }),
    payload: (index: number) => postMessage.mock.calls[index][0] as Record<string, unknown>,
  }
}

describe('DynamicComponentPreview', () => {
  it('keeps demo data until controls are edited, sends overrides without reloading source, and resets them', async () => {
    const wrapper = mountPreview()
    const entry = '.component-hub-preview/' + 'a'.repeat(64) + '.vue'
    const source = '<template><p>引用真实组件的演示</p></template>'
    await wrapper.setProps({ preview: { ...preview, files: { ...preview.files, [entry]: source,
      '__preview_demo__.json': JSON.stringify({ entryFile: entry, componentEntry: preview.entryFile, generatedBy: 'MODEL' }),
    } }, slots: [{ name: 'default', fallbackContent: '文档默认插槽' }] })
    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.payload(0).demoEntry).toBe(entry)
    expect(harness.payload(0).demoProps).toEqual({})
    expect(harness.payload(0).demoSlots).toEqual({})
    await wrapper.find('.preview-controls input').setValue('手动覆盖')
    expect(harness.payload(harness.postMessage.mock.calls.length - 1)).toMatchObject({ demoEntry: entry, demoProps: { text: '手动覆盖' } })
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).preview).toBeUndefined()
    await wrapper.find('.preview-slot-controls input').setValue('指定插槽')
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).demoSlots).toEqual({ default: '指定插槽' })
    await wrapper.find('[title="恢复默认参数"]').trigger('click')
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).demoProps).toEqual({})
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).demoSlots).toEqual({})
    await wrapper.findAll('.preview-tabs button')[1].trigger('click')
    expect(wrapper.find('pre').text()).toContain(source)
    wrapper.unmount()
  })

  it('ignores invalid or mismatched demo metadata and uses the original component', async () => {
    const wrapper = mountPreview()
    await wrapper.setProps({ preview: { ...preview, files: { ...preview.files,
      '__preview_demo__.json': JSON.stringify({ entryFile: '../other.vue', componentEntry: 'different.vue', generatedBy: 'MODEL' }),
    } } })
    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.payload(0).demoEntry).toBeUndefined()
    expect(harness.payload(0).preview).toMatchObject({ entryFile: preview.entryFile })
    wrapper.unmount()
  })

  it('recreates the isolated frame when switching Vue major versions', async () => {
    const wrapper = mountPreview()
    const oldFrame = wrapper.find('iframe').element
    const oldHarness = frameHarness(wrapper)
    oldHarness.ready()
    await wrapper.setProps({ preview: { ...preview, files: { ...preview.files, '__preview_runtime__.json': '{"vueMajor":2}' } } })
    expect(wrapper.find('iframe').element).not.toBe(oldFrame)
    expect(wrapper.find('iframe').attributes('srcdoc')).toContain('/preview-vendor/vue2.min.js')
    expect(oldHarness.postMessage).toHaveBeenCalledTimes(1)
    const harness = frameHarness(wrapper)
    harness.ready()
    expect(harness.payload(0).vueMajor).toBe(2)
    expect(harness.payload(0).preview).toBeDefined()
    await wrapper.setProps({ preview })
    expect(wrapper.find('iframe').attributes('srcdoc')).toContain('/preview-vendor/vue.global.prod.js')
    wrapper.unmount()
  })

  it('synchronizes a Vue 2 custom model event into the controls', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    harness.send({ source: 'component-hub-preview-runtime', type: 'event', renderId: harness.payload(0).renderId,
      name: 'change', modelProp: 'text', value: '双向绑定', payload: '[]' })
    await nextTick()
    expect(harness.payload(harness.postMessage.mock.calls.length - 1).componentProps).toMatchObject({ text: '双向绑定' })
    wrapper.unmount()
  })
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
    const renderId = Number(harness.payload(0).renderId)
    harness.send({ source: 'component-hub-preview-runtime', type: 'scope', renderId, notes: ['lodash-es（预览沙箱未预置该依赖，相关逻辑不会生效）'] })
    await nextTick()
    expect(wrapper.find('.preview-warning').text()).toContain('运行期降级')
    expect(wrapper.text()).toContain('lodash-es')
    wrapper.unmount()
  })

  it('ignores stale completion and error messages', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    const firstId = Number(harness.payload(0).renderId)

    await wrapper.find('.preview-controls input').setValue('新参数')
    await nextTick()
    const latestId = Number(harness.payload(harness.postMessage.mock.calls.length - 1).renderId)
    expect(latestId).toBeGreaterThan(firstId)

    harness.error(firstId, '旧渲染错误')
    harness.rendered(firstId)
    await nextTick()
    expect(wrapper.text()).not.toContain('旧渲染错误')
    expect(wrapper.find('.preview-loading').exists()).toBe(true)

    harness.error(latestId, '当前渲染错误')
    await nextTick()
    expect(wrapper.text()).toContain('当前渲染错误')
    expect(wrapper.find('.preview-loading').exists()).toBe(false)
    wrapper.unmount()
  })
})
