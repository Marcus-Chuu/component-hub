// @vitest-environment jsdom
import { beforeEach, describe, expect, it } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { useComponentDraftStore } from './componentDraft'
import { useUserStore } from './user'

describe('componentDraftStore', () => {
  beforeEach(() => {
    localStorage.clear()
    setActivePinia(createPinia())
  })

  it('keeps AI result ready for the component editor', () => {
    const store = useComponentDraftStore()
    store.useAiDraft({
      name: 'Button 按钮', code: 'Button', componentType: 'BASE', summary: '基础按钮', usageGuide: '用于触发操作', accessibilityGuide: '', compatibilityGuide: '', tags: ['操作'],
      props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [],
    })

    expect(store.aiDraft?.code).toBe('Button')
    expect(store.dirty).toBe(true)
    store.clearAiDraft()
    expect(store.aiDraft).toBeNull()
  })

  it('derives backend permission from trusted profile roles', () => {
    const store = useUserStore()
    store.profile = { id: 1, employeeNo: 'FE1001', name: '维护者', departmentId: 1, departmentName: '前端平台部', roles: ['MAINTAINER'] }
    store.token = 'jwt'
    expect(store.authenticated).toBe(true)
    expect(store.canManage).toBe(true)

    store.profile = { ...store.profile, roles: ['USER'] }
    expect(store.canManage).toBe(false)
  })
})
