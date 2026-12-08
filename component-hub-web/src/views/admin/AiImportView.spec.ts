// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import ElementPlus, { ElMessage, ElSelect } from 'element-plus'
import AiImportView from './AiImportView.vue'
import { adminApi } from '../../api/admin'
import { aiApi } from '../../api/ai'

vi.mock('vue-router', () => ({ useRouter: () => ({ push: vi.fn() }) }))
vi.mock('../../api/admin', () => ({ adminApi: { systems: vi.fn(), repositories: vi.fn() } }))
vi.mock('../../api/ai', () => ({
  aiApi: {
    config: vi.fn(), createRepository: vi.fn(), createRepositoryUpload: vi.fn(), createFile: vi.fn(),
    stream: vi.fn(), status: vi.fn(), result: vi.fn(), cancel: vi.fn(),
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

  afterEach(() => vi.restoreAllMocks())

  it('defaults to click upload even when the selected system has a repository', async () => {
    const wrapper = mountView()
    await flushPromises()
    expect(wrapper.find('input[type="file"]').exists()).toBe(true)
    expect(wrapper.find('input[placeholder="src/components/Button/index.vue"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('点击上传组件文件')
    expect(wrapper.text()).not.toContain('当前系统没有可用仓库')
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
