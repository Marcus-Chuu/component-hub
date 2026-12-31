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
  it('does not send unchanged Vue 2 model arrays back to the frame', async () => {
    const wrapper = mountPreview()
    await wrapper.setProps({ attributes: [{ name: 'files', dataType: 'array', defaultValue: '[]', description: '', optionalValues: '' }] })
    const harness = frameHarness(wrapper)
    harness.ready()
    const emitFiles = (id: number) => harness.send({
      source: 'component-hub-preview-runtime', type: 'event', name: 'input', modelProp: 'files',
      renderId: harness.payload(harness.postMessage.mock.calls.length - 1).renderId, value: [{ id }],
    })
    emitFiles(1)
    await nextTick()
    expect(harness.postMessage).toHaveBeenCalledTimes(2)
    emitFiles(1)
    await nextTick()
    expect(harness.postMessage).toHaveBeenCalledTimes(2)
    emitFiles(2)
    await nextTick()
    expect(harness.payload(2).componentProps).toEqual({ files: [{ id: 2 }] })
    wrapper.unmount()
  })

  it('keeps a path to example code when runtime mounting fails', async () => {
    const wrapper = mountPreview()
    const harness = frameHarness(wrapper)
    harness.ready()
    harness.error(Number(harness.payload(0).renderId), 'missing corporate dependency')
    await nextTick()
    expect(wrapper.get('.preview-error').text()).toContain('查看维护诊断')
    expect(wrapper.get('.preview-error details').text()).toContain('src/components/Widget.vue')
    await wrapper.get('.preview-error button').trigger('click')
    expect(wrapper.find('.preview-code-panel').exists()).toBe(true)
    wrapper.unmount()
  })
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

  it('preserves the same iframe and edited values across code and controls toggles', async () => {
    const wrapper = mountPreview()
    const frame = wrapper.get('iframe').element
    await wrapper.get('.preview-control-list input').setValue('修改后')
    await wrapper.get('[title="收起参数"]').trigger('click')
    expect(wrapper.get('.preview-controls').isVisible()).toBe(false)
    await wrapper.findAll('.preview-tabs button')[1]!.trigger('click')
    expect(wrapper.get('pre').text()).toContain('修改后')
    await wrapper.findAll('.preview-tabs button')[0]!.trigger('click')
    await wrapper.get('[title="展开参数"]').trigger('click')
    expect(wrapper.get('iframe').element).toBe(frame)
    expect((wrapper.get('.preview-control-list input').element as HTMLInputElement).value).toBe('修改后')
    wrapper.unmount()
  })

  it('copies named slots and preserves user text without creating Vue expressions', async () => {
    const wrapper = mountPreview()
    await wrapper.setProps({ slots: [
      { name: 'default', fallbackContent: '<测试> & 文件' },
      { name: 'header', fallbackContent: '{{title}}' },
    ] })
    await wrapper.findAll('.preview-tabs button')[1]!.trigger('click')
    const code = wrapper.get('pre').text()
    expect(code).toContain('&lt;测试> &amp; 文件')
    expect(code).toContain('<template #header>')
    expect(code).not.toContain('{{title}}')
    wrapper.unmount()
  })

  it('exits loading and replaces a nonresponsive iframe on retry', async () => {
    vi.useFakeTimers()
    const wrapper = mountPreview()
    try {
      const frame = wrapper.get('iframe').element
      await vi.advanceTimersByTimeAsync(20001)
      expect(wrapper.get('.preview-error').text()).toContain('加载超时')
      await wrapper.get('.refresh-preview').trigger('click')
      expect(wrapper.get('iframe').element).not.toBe(frame)
      expect(wrapper.find('.preview-loading').exists()).toBe(true)
    } finally { wrapper.unmount(); vi.useRealTimers() }
  })
})
