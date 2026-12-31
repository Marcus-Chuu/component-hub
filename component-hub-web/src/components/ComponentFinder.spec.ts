// @vitest-environment jsdom
import { mount } from '@vue/test-utils'
import { nextTick } from 'vue'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import ComponentFinder from './ComponentFinder.vue'

const { push, components } = vi.hoisted(() => ({ push: vi.fn(), components: vi.fn() }))
vi.mock('vue-router', () => ({ useRouter: () => ({ push }) }))
vi.mock('../api/catalog', () => ({ catalogApi: { components } }))

const upload = { code: 'FileUpload', name: '上传' }
const button = { code: 'ActionButton', name: '按钮' }

function openFinder() {
  const wrapper = mount(ComponentFinder, { props: { userId: 8 } })
  wrapper.vm.open()
  return wrapper
}

describe('ComponentFinder', () => {
  beforeEach(() => {
    vi.useFakeTimers()
    HTMLDialogElement.prototype.showModal = function () { this.open = true }
    HTMLDialogElement.prototype.close = function () { this.open = false }
  })

  afterEach(() => {
    vi.useRealTimers()
    vi.resetAllMocks()
    localStorage.clear()
  })

  it('deduplicates saved and recent entries and leaves IME selection keys untouched', async () => {
    localStorage.setItem('component-hub:8:favorites', JSON.stringify([upload]))
    localStorage.setItem('component-hub:8:recent', JSON.stringify([upload, button]))
    const wrapper = openFinder()
    await nextTick()
    const input = wrapper.get('input')
    expect(wrapper.findAll('[role=option]')).toHaveLength(2)
    for (const key of ['ArrowDown', 'ArrowUp', 'Enter']) {
      const event = new KeyboardEvent('keydown', { key, isComposing: true, cancelable: true })
      input.element.dispatchEvent(event)
      expect(event.defaultPrevented).toBe(false)
    }
    expect(push).not.toHaveBeenCalled()
    await input.trigger('keydown', { key: 'ArrowUp' })
    expect(input.attributes('aria-activedescendant')).toBe('find-1')
    await input.trigger('keydown', { key: 'Enter' })
    expect(push).toHaveBeenCalledWith({ name: 'components', params: { code: button.code }, query: {} })
    expect(components).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('debounces changes and ignores a late response even if the transport ignores abort', async () => {
    let finish!: (data: unknown) => void
    components.mockReturnValueOnce(new Promise(resolve => { finish = resolve }))
      .mockResolvedValueOnce({ records: [button] })
    const wrapper = openFinder()
    const input = wrapper.get('input')
    await input.setValue('F')
    await vi.advanceTimersByTimeAsync(150)
    await input.setValue('File')
    await vi.advanceTimersByTimeAsync(200)
    expect(components).toHaveBeenCalledTimes(1)
    const signal = components.mock.calls[0]![1] as AbortSignal
    await input.setValue('Button')
    expect(signal.aborted).toBe(true)
    await vi.advanceTimersByTimeAsync(200)
    finish({ records: [upload] })
    await vi.advanceTimersByTimeAsync(0)
    expect(wrapper.get('[role=option]').text()).toContain(button.name)
    await input.trigger('keydown', { key: 'ArrowDown' })
    await input.trigger('keydown', { key: 'Enter' })
    expect(push).toHaveBeenCalledWith({
      name: 'components', params: { code: button.code }, query: { keyword: 'Button', scope: 'all' },
    })
    wrapper.unmount()
  })

  it('retries with the same keyword after a failure', async () => {
    components.mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce({ records: [upload] })
    const wrapper = openFinder()
    await wrapper.get('input').setValue('上传')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[role=status]').text()).toContain('暂时不可用')
    await wrapper.get('.finder-more').trigger('click')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[role=option]').text()).toContain(upload.code)
    expect(components.mock.calls[1]![0].keyword).toBe('上传')
    wrapper.unmount()
  })
})
