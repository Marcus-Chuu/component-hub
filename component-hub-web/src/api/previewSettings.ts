import { http, type ApiResponse } from './http'

export interface PreviewOptions {
  registry: string
  onDemand: boolean
  legacyPeerDeps: boolean
  maxPackages: number
  failureMinutes: number
}

export interface PreviewSettings {
  options: PreviewOptions
  trusted: boolean
  strict: boolean
  installing: boolean
  toolsAvailable: boolean
}

const path = '/admin/preview-settings'
export const previewSettingsApi = {
  async read() { return (await http.get<ApiResponse<PreviewSettings>>(path)).data.data },
  async save(options: PreviewOptions) { return (await http.put<ApiResponse<PreviewSettings>>(path, options)).data.data },
  async retry() { await http.post(path + '/retry') },
}
