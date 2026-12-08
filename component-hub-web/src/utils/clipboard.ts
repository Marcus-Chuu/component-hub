/**
 * description : 复制文本到剪贴板
 * 剪贴板 API 只在安全上下文（https 或 localhost）可用，用局域网 IP 走 http 访问时
 * navigator.clipboard 是 undefined，必须退回 execCommand 才能复制
 *
 * @param text 待复制文本
 * @returns 是否复制成功
 */
export async function copyText(text: string): Promise<boolean> {
  const value = String(text ?? '')
  if (!value) return false
  if (typeof navigator !== 'undefined' && navigator.clipboard && window.isSecureContext) {
    try {
      await navigator.clipboard.writeText(value)
      return true
    } catch {
      // 权限被拒或文档失焦时继续走兜底方案
    }
  }
  return legacyCopy(value)
}

/**
 * description : 兼容非安全上下文的复制兜底：临时 textarea + execCommand
 *
 * @param value 待复制文本
 * @returns 是否复制成功
 */
function legacyCopy(value: string): boolean {
  if (typeof document === 'undefined') return false
  const area = document.createElement('textarea')
  try {
    area.value = value
    area.setAttribute('readonly', 'readonly')
    area.style.position = 'fixed'
    area.style.top = '-1000px'
    area.style.opacity = '0'
    document.body.appendChild(area)
    area.select()
    area.setSelectionRange(0, area.value.length)
    return document.execCommand('copy')
  } catch {
    return false
  } finally {
    area.remove()
  }
}
