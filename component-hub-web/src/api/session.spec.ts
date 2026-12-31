// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { AxiosError, type InternalAxiosRequestConfig } from 'axios'
import { authApi } from './auth'
import { authToken, expireSession, http, PROFILE_STORAGE_KEY, TOKEN_STORAGE_KEY } from './http'
import { useUserStore } from '../stores/user'

const original = http.defaults.adapter
const expired = vi.fn()
const account = { id: 1, employeeNo: 'E01', name: '员工', departmentId: 2, departmentName: '研发', roles: ['USER'] }

function reject(config: InternalAxiosRequestConfig, status = 401): never {
  throw new AxiosError('request failed', undefined, config, undefined, {
    config, data: { message: '请求失败' }, status, statusText: '', headers: {},
  })
}

describe('登录凭证生命周期', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    localStorage.clear()
    expired.mockClear()
    window.addEventListener('component-hub:unauthorized', expired)
  })
  afterEach(() => {
    window.removeEventListener('component-hub:unauthorized', expired)
    http.defaults.adapter = original
  })

  it('没有凭证时不加载资料或后台，注册仍可获取部门', async () => {
    const adapter = vi.fn(async (config: InternalAxiosRequestConfig) => ({
      config, status: 200, statusText: 'OK', headers: {}, data: { data: [] },
    }))
    http.defaults.adapter = adapter
    const user = useUserStore()
    await user.restore()
    await expect(http.get('/admin/components')).rejects.toMatchObject({ code: 'ERR_CANCELED' })
    await authApi.departments()
    expect(adapter).toHaveBeenCalledTimes(1)
    expect(adapter.mock.calls[0][0].url).toBe('/public/departments')
    expect(expired).not.toHaveBeenCalled()
  })

  it('错误密码只交给表单处理，不携带或清理旧凭证', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'old')
    http.defaults.adapter = async config => {
      expect(config.headers.Authorization).toBeUndefined()
      return reject(config)
    }
    await expect(authApi.login('demo', 'wrong')).rejects.toMatchObject({ response: { status: 401 } })
    expect(expired).not.toHaveBeenCalled()
    expect(authToken()).toBe('old')
  })

  it('仅首个有效的业务 401 触发失效，迟到请求不能注销新会话', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'old')
    localStorage.setItem(PROFILE_STORAGE_KEY, JSON.stringify(account))
    http.defaults.adapter = async config => reject(config)
    await Promise.allSettled([http.get('/admin/systems'), http.get('/admin/components'), http.get('/public/components')])
    expect(expired).toHaveBeenCalledTimes(1)
    expect(localStorage.getItem(PROFILE_STORAGE_KEY)).toBeNull()
    localStorage.setItem(TOKEN_STORAGE_KEY, 'new')
    expireSession('old')
    expect(authToken()).toBe('new')
    expect(expired).toHaveBeenCalledTimes(1)
  })

  it('并发刷新只查一次资料，损坏的显示缓存不会中断请求', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'active')
    localStorage.setItem(PROFILE_STORAGE_KEY, '{')
    const adapter = vi.fn(async (config: InternalAxiosRequestConfig) => ({
      config, status: 200, statusText: 'OK', headers: {}, data: { data: account },
    }))
    http.defaults.adapter = adapter
    const user = useUserStore()
    await Promise.all([user.restore(), user.restore()])
    await user.restore()
    expect(adapter).toHaveBeenCalledTimes(1)
    expect(user.profile).toMatchObject(account)
    expect(user.canManage).toBe(false)
    user.logout()
    expect(user.notice).toBe('')
    expect(authToken()).toBe('')
  })

  it('刷新时 503 保留凭证，重试收到 401 时清理会话', async () => {
    localStorage.setItem(TOKEN_STORAGE_KEY, 'expired')
    const user = useUserStore()
    http.defaults.adapter = async config => reject(config, 503)
    await user.restore()
    expect(user.restoreError).toContain('重试')
    expect(authToken()).toBe('expired')
    expect(expired).not.toHaveBeenCalled()
    http.defaults.adapter = async config => reject(config)
    await user.restore()
    expect(user.authenticated).toBe(false)
    expect(user.notice).toContain('登录已失效')
    expect(user.restoreError).toBe('')
    expect(authToken()).toBe('')
  })
})
