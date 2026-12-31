// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus, { ElMessage, ElSelect } from 'element-plus'
import AiImportView from './AiImportView.vue'
import { adminApi } from '../../api/admin'
import { aiApi } from '../../api/ai'

const route = vi.hoisted(() => ({ query: {} as Record<string, string> }))
vi.mock('vue-router', () => ({ useRoute: () => route, useRouter: () => ({ push: vi.fn(), replace: vi.fn() }) }))
vi.mock('../../api/admin', () => ({ adminApi: { systems: vi.fn(), repositories: vi.fn() } }))
vi.mock('../../api/ai', () => ({
  aiApi: {
    config: vi.fn(), createRepository: vi.fn(), createRepositoryUpload: vi.fn(), createFile: vi.fn(),
    stream: vi.fn(), status: vi.fn(), result: vi.fn(), cancel: vi.fn(), recent: vi.fn(), retry: vi.fn(),
  },
}))

function mountView() {
  return mount(AiImportView, { global: { plugins: [createPinia(), ElementPlus] } })
}

async function selectFile(wrapper: ReturnType<typeof mountView>, file?: File) {
  const input = wrapper.get('input[type="file"]')
  Object.defineProperty(input.element, 'files', { configurable: true, value: file ? [file] : [] })
  await input.trigger('change')
}

describe('AI import file upload', () => {
  beforeEach(() => {
    vi.clearAllMocks()
    route.query = {}
    vi.mocked(aiApi.recent).mockResolvedValue([])
    vi.mocked(adminApi.systems).mockResolvedValue({ items: [{ id: 1, name: '组件系统' }] } as never)
    vi.mocked(adminApi.repositories).mockResolvedValue([
      { id: 1, systemId: 1, enabled: true, repoUrl: 'https://git.example/ui.git', defaultBranch: 'main' },
    ] as never)
    vi.mocked(aiApi.config).mockResolvedValue({
      models: [{ code: 'deepseek-flash', name: 'DeepSeek V4.1 Flash' }, { code: 'deepseek-v4-pro', name: 'DeepSeek V4 Pro' }],
      defaultModel: 'deepseek-flash',
    })
    vi.mocked(aiApi.createFile).mockResolvedValue({ taskId: 23 })
    vi.mocked(aiApi.createRepositoryUpload).mockResolvedValue({ taskId: 23 })
    vi.mocked(aiApi.stream).mockResolvedValue(undefined)
    vi.mocked(aiApi.status).mockResolvedValue({ id: 23, status: 'COMPLETED', stage: '完成', progress: 100 })
    vi.mocked(aiApi.result).mockResolvedValue({
      generationMode: 'MODEL', modelName: 'deepseek-flash', warnings: [],
      draft: { name: '按钮', code: 'Button', summary: '', props: [], events: [], slots: [], methods: [], examples: [] },
    } as never)
    vi.spyOn(ElMessage, 'success').mockImplementation(() => undefined as never)
    vi.spyOn(ElMessage, 'error').mockImplementation(() => undefined as never)
  })

  afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks() })

  it('defaults to click upload even when the selected system has a repository', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.find('input[type="file"]').exists()).toBe(true)
    expect(wrapper.find('input[placeholder="src/components/Button/index.vue"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('点击上传组件文件')
    expect(wrapper.text()).not.toContain('当前系统没有可用仓库')
    wrapper.unmount()
  })

  it('keeps file parsing available when repository configuration fails', async () => {
    vi.mocked(adminApi.repositories).mockRejectedValue(new Error('unavailable'))
    const wrapper = mountView(); await flushPromises()
    expect(wrapper.text()).toContain('仓库配置加载失败，仍可使用单文件上传')
    await selectFile(wrapper, new File(['source'], 'Button.vue'))
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    expect(aiApi.createFile).toHaveBeenCalled()
    wrapper.unmount()
  })

  it('can resume a completed task from its URL without uploading again', async () => {
    route.query = { taskId: '23' }
    const wrapper = mountView(); await flushPromises()
    expect(aiApi.status).toHaveBeenCalledWith(23)
    expect(aiApi.result).toHaveBeenCalledWith(23)
    expect(aiApi.createFile).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('解析结果')
    wrapper.unmount()
  })

  it('makes a failed model configuration visible and reloadable', async () => {
    vi.mocked(aiApi.config).mockRejectedValueOnce(new Error('unavailable'))
    const wrapper = mountView(); await flushPromises()
    expect(wrapper.text()).toContain('模型列表加载失败，请重试')
    expect(wrapper.get('.ai-actions .primary-button').attributes('disabled')).toBeDefined()
    await wrapper.findAll('button').find(item => item.text() === '重新加载配置')!.trigger('click')
    await flushPromises()
    expect(wrapper.text()).not.toContain('模型列表加载失败，请重试')
    wrapper.unmount()
  })

  it('submits the chosen component to the file endpoint without requiring a path', async () => {
    const wrapper = mountView()
    await flushPromises()
    const file = new File(['<template><button>OK</button></template>'], 'Button.vue')
    await selectFile(wrapper, file)
    expect(wrapper.text()).toContain('Button.vue')
    await wrapper.get('.ai-actions .primary-button').trigger('click')
    await flushPromises()
    expect(aiApi.createFile).toHaveBeenCalledWith(expect.objectContaining({ systemId: 1, modelName: 'deepseek-flash', file }))
    expect(aiApi.createRepository).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('解析结果')
    wrapper.unmount()
  })

  it('rejects unsupported, empty and oversized files while keeping the previous valid file', async () => {
    const wrapper = mountView()
    await flushPromises()
    await selectFile(wrapper, new File(['<template />'], 'Valid.vue'))
    await selectFile(wrapper, new File(['invalid'], 'invalid.exe'))
    expect(ElMessage.error).toHaveBeenCalledWith('请选择 Vue / TS / JS / 文档文件')
    await selectFile(wrapper, new File([], 'Empty.vue'))
    expect(ElMessage.error).toHaveBeenCalledWith('文件内容为空，请选择有效的组件文件')
    const oversized = new File(['source'], 'Large.vue')
    Object.defineProperty(oversized, 'size', { value: 10 * 1024 * 1024 + 1 })
    await selectFile(wrapper, oversized)
    expect(ElMessage.error).toHaveBeenCalledWith('单文件不能超过 10 MB')
    await selectFile(wrapper)
    expect(wrapper.text()).toContain('Valid.vue')
    await wrapper.get('.ai-remove-file').trigger('click')
    expect(wrapper.text()).not.toContain('Valid.vue')
    await wrapper.get('.ai-actions .primary-button').trigger('click')
    await flushPromises()
    expect(aiApi.createFile).not.toHaveBeenCalled()
    expect(ElMessage.error).toHaveBeenCalledWith('请选择要解析的组件文件')
    wrapper.unmount()
  })

  it('uploads the file in repository mode without a manually entered component path', async () => {
    const wrapper = mountView()
    await flushPromises()
    const repositoryButton = wrapper.findAll('.mode-switch button').find((button) => button.text().includes('仓库解析'))!
    await repositoryButton.trigger('click')
    expect(wrapper.find('input[type="file"]').exists()).toBe(true)
    expect(wrapper.get('.ai-form-grid').text()).not.toContain('组件路径')
    expect(wrapper.find('input[placeholder="src/components/Button/index.vue"]').exists()).toBe(false)
    const file = new File(['<template><button>OK</button></template>'], 'index.vue')
    await selectFile(wrapper, file)
    await wrapper.get('.ai-actions .primary-button').trigger('click')
    await flushPromises()
    expect(aiApi.createRepositoryUpload).toHaveBeenCalledWith({
      systemId: 1, componentType: 'BASE', modelName: 'deepseek-flash', branch: 'main', guidance: '', file,
    })
    expect(aiApi.createFile).not.toHaveBeenCalled()
    expect(aiApi.createRepository).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('解析结果')
    wrapper.unmount()
  })

  it('validates an existing file again after switching to repository mode', async () => {
    const wrapper = mountView()
    await flushPromises()
    await selectFile(wrapper, new File(['document'], 'Guide.pdf'))
    await wrapper.findAll('.mode-switch button').find((button) => button.text().includes('仓库解析'))!.trigger('click')
    await wrapper.get('.ai-actions .primary-button').trigger('click')
    await flushPromises()
    expect(ElMessage.error).toHaveBeenCalledWith('仓库解析请选择 Vue / TS / JS / JSON / MD / TXT 文件')
    expect(aiApi.createRepositoryUpload).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('keeps queue status and progress when heartbeat events have a null percentage', async () => {
    let complete!: () => void
    vi.mocked(aiApi.stream).mockImplementation(async (_id, onEvent) => {
      onEvent({ type: 'stage-progress', stage: 'model-queued', progress: 62, message: '模型正在排队' })
      onEvent({ type: 'heartbeat', stage: 'heartbeat', progress: null, message: '连接正常' })
      await new Promise<void>(resolve => { complete = resolve })
    })
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    expect(wrapper.get('.task-phases [aria-current="step"]').text()).toContain('模型生成')
    expect(wrapper.get('.ai-progress-panel').text()).toContain('62%')
    expect(wrapper.get('.ai-progress-panel').text()).toContain('模型正在排队')
    expect(wrapper.get('.ai-progress-panel').text()).not.toContain('连接正常')
    complete(); await flushPromises(); wrapper.unmount()
  })

  it('falls back from an idle stream and retries transient status errors without resubmission', async () => {
    vi.mocked(aiApi.stream).mockImplementation(async (_, __, signal) => {
      await new Promise((_, reject) => signal?.addEventListener('abort', () => reject(new Error('idle'))))
    })
    vi.mocked(aiApi.status).mockRejectedValueOnce({ response: { status: 503 } })
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    vi.useFakeTimers()
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    await vi.advanceTimersByTimeAsync(47000); await flushPromises()
    expect(aiApi.createFile).toHaveBeenCalledTimes(1)
    expect(aiApi.status).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('解析结果')
    wrapper.unmount()
  })

  it('continues status polling beyond the old three minute limit for a slow queued model', async () => {
    vi.mocked(aiApi.config).mockResolvedValue({ models: [{ code: 'deepseek-flash', name: 'Flash' }], defaultModel: 'deepseek-flash', maxWaitSeconds: 600 })
    vi.mocked(aiApi.stream).mockRejectedValue(new Error('connection closed'))
    let queries = 0
    vi.mocked(aiApi.status).mockImplementation(async () => ++queries <= 70
      ? { id: 23, status: 'RUNNING', stage: 'model-queued', progress: 62 }
      : { id: 23, status: 'COMPLETED', stage: '完成', progress: 100 })
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    vi.useFakeTimers()
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    await vi.advanceTimersByTimeAsync(180_000); await flushPromises()
    expect(queries).toBeGreaterThan(65)
    expect(wrapper.text()).toContain('解析结果')
    expect(ElMessage.error).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('checks a running task after a normally closed stream before requesting its result', async () => {
    vi.mocked(aiApi.status).mockResolvedValueOnce({ id: 23, status: 'RUNNING', stage: 'model-running', progress: 62 })
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    expect(aiApi.status).toHaveBeenCalledTimes(2)
    expect(wrapper.text()).toContain('解析结果')
    wrapper.unmount()
  })

  it('ignores late progress after cancellation and closes the progress connection', async () => {
    let emit!: Parameters<typeof aiApi.stream>[1]
    let finish!: () => void
    let signal: AbortSignal | undefined
    vi.mocked(aiApi.cancel).mockResolvedValue(undefined)
    vi.mocked(aiApi.stream).mockImplementation(async (_id, onEvent, incomingSignal) => {
      emit = onEvent; signal = incomingSignal
      await new Promise<void>(resolve => { finish = resolve })
    })
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    const cancel = wrapper.findAll('button').find(button => button.text().includes('取消任务'))!
    await cancel.trigger('click'); await flushPromises()
    expect(aiApi.cancel).toHaveBeenCalledWith(23)
    expect(signal?.aborted).toBe(true)
    emit({ type: 'stage-progress', stage: 'model-running', progress: 80, message: '不应覆盖已取消状态' })
    finish(); await flushPromises()
    expect(wrapper.text()).not.toContain('不应覆盖已取消状态')
    expect(aiApi.result).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('cancels the created task if cancellation happens before task creation returns', async () => {
    let created!: (value: {taskId: number}) => void
    vi.mocked(aiApi.createFile).mockImplementation(() => new Promise(resolve => { created = resolve }))
    vi.mocked(aiApi.cancel).mockResolvedValue(undefined)
    const wrapper = mountView(); await flushPromises(); await selectFile(wrapper, new File(['source'], 'Button.vue'))
    await wrapper.get('.ai-actions .primary-button').trigger('click'); await flushPromises()
    await wrapper.findAll('button').find(button => button.text().includes('取消任务'))!.trigger('click'); await flushPromises()
    created({ taskId: 23 }); await flushPromises()
    expect(aiApi.cancel).toHaveBeenCalledWith(23)
    expect(aiApi.stream).not.toHaveBeenCalled()
    expect(aiApi.result).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('defaults to Flash and submits the Pro API ID when the model selection changes', async () => {
    const wrapper = mountView()
    await flushPromises()
    const modelSelect = wrapper.findAllComponents(ElSelect).find((select) => select.props('placeholder') === '请选择模型')!
    expect(modelSelect.props('modelValue')).toBe('deepseek-flash')
    expect(modelSelect.text()).toContain('DeepSeek V4.1 Flash')
    modelSelect.vm.$emit('update:modelValue', 'deepseek-v4-pro')
    const file = new File(['<template><button>OK</button></template>'], 'Button.vue')
    await selectFile(wrapper, file)
    await wrapper.get('.ai-actions .primary-button').trigger('click')
    await flushPromises()
    expect(aiApi.createFile).toHaveBeenCalledWith(expect.objectContaining({ modelName: 'deepseek-v4-pro', file }))
    wrapper.unmount()
  })
})
