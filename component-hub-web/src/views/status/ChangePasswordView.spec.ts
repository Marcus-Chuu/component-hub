// @vitest-environment jsdom
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import ChangePasswordView from './ChangePasswordView.vue'
import { authApi } from '../../api/auth'
import { useUserStore } from '../../stores/user'
const replace = vi.hoisted(() => vi.fn())
vi.mock('vue-router', () => ({ useRouter: () => ({ replace }) }))
vi.mock('../../api/auth', () => ({ authApi: { changePassword: vi.fn() } }))

describe('self service password change', () => {
  function mountView(required = true) {
    const pinia = createPinia(); setActivePinia(pinia)
    const user = useUserStore()
    user.profile = { id: 2, employeeNo: 'E2', name: '张三', departmentId: 1, departmentName: '研发部', roles: ['ADMIN'], passwordChangeRequired: required }
    user.token = 'test-token'
    return { wrapper: mount(ChangePasswordView, { global: { plugins: [pinia] } }), user }
  }
  beforeEach(() => { vi.clearAllMocks(); localStorage.clear(); vi.mocked(authApi.changePassword).mockResolvedValue(undefined) })
  it('requires a matching confirmation before submitting', async () => {
    const { wrapper } = mountView()
    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('Initial123'); await inputs[1]!.setValue('NewPassword123'); await inputs[2]!.setValue('OtherPassword123')
    await wrapper.get('form').trigger('submit')
    expect(authApi.changePassword).not.toHaveBeenCalled()
    expect(wrapper.text()).toContain('两次输入的密码不一致')
    wrapper.unmount()
  })
  it('clears the old session and opens login after a successful password change', async () => {
    const { wrapper, user } = mountView()
    const inputs = wrapper.findAll('input')
    await inputs[0]!.setValue('Initial123'); await inputs[1]!.setValue('NewPassword123'); await inputs[2]!.setValue('NewPassword123')
    await wrapper.get('form').trigger('submit'); await flushPromises()
    expect(authApi.changePassword).toHaveBeenCalled()
    expect(user.authenticated).toBe(false)
    expect(inputs.every(input => input.element.value === '')).toBe(true)
    expect(replace).toHaveBeenCalledWith('/login')
    wrapper.unmount()
  })

  it('enables submission only after all fields have content', async () => {
    const { wrapper } = mountView()
    const submit = wrapper.get<HTMLButtonElement>('[type="submit"]')
    expect(submit.element.disabled).toBe(true)
    for (const input of wrapper.findAll('input')) await input.setValue('NewPassword123')
    expect(submit.element.disabled).toBe(false)
    expect(wrapper.text()).toContain('修改密码后需要重新登录。')
    wrapper.unmount()
  })

  it('shows field errors on blur and associates them with the input', async () => {
    const { wrapper } = mountView()
    const input = wrapper.get('#password')
    await input.setValue('short')
    expect(wrapper.find('#password-error').exists()).toBe(false)
    await input.trigger('blur')
    expect(wrapper.get('#password-error').text()).toContain('8～64')
    expect(input.attributes('aria-invalid')).toBe('true')
    expect(input.attributes('aria-describedby')).toBe('password-hint password-error')
    await input.setValue('ValidPassword123')
    expect(wrapper.find('#password-error').exists()).toBe(false)
    wrapper.unmount()
  })

  it.each([
    ['Initial123', '新密码不能与当前密码相同'],
    ['中'.repeat(25), '密码内容过长，请减少中文或特殊字符'],
    ['a'.repeat(65), '新密码需为 8～64 个字符'],
    [' '.repeat(8), '请输入新密码'],
  ])('rejects an invalid new password before sending a request: %s', async (password, message) => {
    const { wrapper } = mountView()
    await wrapper.get('#currentPassword').setValue('Initial123')
    await wrapper.get('#password').setValue(password)
    await wrapper.get('#confirmPassword').setValue(password)
    await wrapper.get('form').trigger('submit')
    expect(authApi.changePassword).not.toHaveBeenCalled()
    expect(wrapper.get('#password-error').text()).toBe(message)
    wrapper.unmount()
  })

  it('toggles each password independently without submitting or changing its value', async () => {
    const { wrapper } = mountView()
    await wrapper.get('#password').setValue('NewPassword123')
    await wrapper.get('[aria-label="显示新密码"]').trigger('click')
    expect(wrapper.get('#password').attributes('type')).toBe('text')
    expect(wrapper.get('#currentPassword').attributes('type')).toBe('password')
    expect(wrapper.get('[aria-label="隐藏新密码"]').attributes('aria-pressed')).toBe('true')
    await wrapper.get('[aria-label="隐藏新密码"]').trigger('click')
    expect(wrapper.get<HTMLInputElement>('#password').element.value).toBe('NewPassword123')
    expect(wrapper.get('#password').attributes('type')).toBe('password')
    expect(authApi.changePassword).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('keeps the session on a server field error and focuses the corrected field', async () => {
    vi.mocked(authApi.changePassword).mockRejectedValueOnce({
      isAxiosError: true, response: { data: { code: 'PASSWORD_CURRENT', message: '当前密码不正确' } },
    })
    const { wrapper, user } = mountView()
    const target = document.createElement('div')
    document.body.appendChild(target)
    // Attach the rendered form so browser focus behavior can be checked in jsdom.
    target.appendChild(wrapper.element)
    await wrapper.get('#currentPassword').setValue('Initial123')
    await wrapper.get('#password').setValue('NewPassword123')
    await wrapper.get('#confirmPassword').setValue('NewPassword123')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('#currentPassword-error').text()).toBe('当前密码不正确')
    expect(document.activeElement).toBe(wrapper.get('#currentPassword').element)
    expect(user.authenticated).toBe(true)
    expect(replace).not.toHaveBeenCalled()
    await wrapper.get('#currentPassword').setValue('CorrectPassword123')
    expect(wrapper.find('#currentPassword-error').exists()).toBe(false)
    wrapper.unmount(); target.remove()
  })

  it('retains form values after a network failure and allows retry', async () => {
    vi.mocked(authApi.changePassword).mockRejectedValueOnce(new Error('Network Error'))
    const { wrapper, user } = mountView()
    await wrapper.get('#currentPassword').setValue('Initial123')
    await wrapper.get('#password').setValue('NewPassword123')
    await wrapper.get('#confirmPassword').setValue('NewPassword123')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.get('.password-form-error').text()).toBe('密码修改失败，请稍后重试')
    expect(wrapper.get<HTMLInputElement>('#password').element.value).toBe('NewPassword123')
    expect(wrapper.get<HTMLButtonElement>('[type="submit"]').element.disabled).toBe(false)
    expect(user.authenticated).toBe(true)
    wrapper.unmount()
  })

  it('prevents repeated submissions and disables editing while saving', async () => {
    let finish!: () => void
    vi.mocked(authApi.changePassword).mockReturnValueOnce(new Promise<void>(resolve => { finish = resolve }))
    const { wrapper } = mountView()
    await wrapper.get('#currentPassword').setValue('Initial123')
    await wrapper.get('#password').setValue('NewPassword123')
    await wrapper.get('#confirmPassword').setValue('NewPassword123')
    await wrapper.get('form').trigger('submit')
    await wrapper.get('form').trigger('submit')
    expect(authApi.changePassword).toHaveBeenCalledTimes(1)
    expect(wrapper.findAll('input').every(input => input.element.disabled)).toBe(true)
    expect(wrapper.get('form').attributes('aria-busy')).toBe('true')
    expect(wrapper.text()).toContain('正在保存…')
    finish(); await flushPromises()
    wrapper.unmount()
  })

  it('allows ordinary changes to be cancelled without logging out', async () => {
    const { wrapper, user } = mountView(false)
    expect(wrapper.text()).not.toContain('请先修改初始密码')
    await wrapper.get('.password-secondary').trigger('click')
    expect(replace).toHaveBeenCalledWith('/')
    expect(user.authenticated).toBe(true)
    expect(authApi.changePassword).not.toHaveBeenCalled()
    wrapper.unmount()
  })

  it('offers logout instead of cancellation when an initial password change is required', async () => {
    const { wrapper, user } = mountView()
    expect(wrapper.get('h1').text()).toBe('修改初始密码')
    expect(wrapper.get('.password-secondary').text()).toBe('退出登录')
    await wrapper.get('.password-secondary').trigger('click')
    await flushPromises()
    expect(user.authenticated).toBe(false)
    expect(replace).toHaveBeenCalledWith('/login')
    expect(authApi.changePassword).not.toHaveBeenCalled()
    wrapper.unmount()
  })
})
