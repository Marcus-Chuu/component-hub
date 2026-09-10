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

http.interceptors.request.use((config) => {
  const token = authToken()
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

http.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response?.status === 401) {
      localStorage.removeItem(TOKEN_STORAGE_KEY)
      localStorage.removeItem(PROFILE_STORAGE_KEY)
      window.dispatchEvent(new CustomEvent('component-hub:unauthorized'))
    }
    return Promise.reject(error)
  },
)
