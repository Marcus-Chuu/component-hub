import axios from 'axios'

export interface ApiResponse<T> {
  code: string
  message: string
  data: T
  traceId: string
}

export const TOKEN_STORAGE_KEY = 'component-hub-token'
export const PROFILE_STORAGE_KEY = 'component-hub-profile'
export const authToken = () => localStorage.getItem(TOKEN_STORAGE_KEY) ?? ''

export const http = axios.create({
  baseURL: '/api',
  timeout: 30000,
})

/** 只允许当前会话的首个 401 触发失效，忽略并发响应、退出或换号前发出的请求。 */
export function expireSession(token: string) {
  if (!token || token !== authToken()) return
  localStorage.removeItem(TOKEN_STORAGE_KEY)
  localStorage.removeItem(PROFILE_STORAGE_KEY)
  window.dispatchEvent(new CustomEvent('component-hub:unauthorized'))
}

http.interceptors.request.use((config) => {
  // 登录失败属于表单校验。业务请求有凭证时始终交给服务端检查有效性。
  const url = config.url || ''
  if (url === '/auth/login' || url === '/auth/register') return config
  const token = authToken()
  if (!token && url === '/public/departments') return config
  if (!token) throw new axios.CanceledError('当前没有登录会话')
  config.headers.Authorization = `Bearer ${token}`
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error) => {
    const header = error.config?.headers?.Authorization
    if (typeof header === 'string' && header.startsWith('Bearer ')) {
      const token = header.slice(7)
      if (error.response?.status === 401) {
        expireSession(token)
        return Promise.reject(new axios.CanceledError('登录已失效'))
      }
      if (error.response?.data?.code === 'PASSWORD_CHANGE_REQUIRED' && token === authToken()) {
        window.dispatchEvent(new CustomEvent('component-hub:password-required'))
        return Promise.reject(new axios.CanceledError('需要修改密码'))
      }
    }
    return Promise.reject(error)
  },
)
