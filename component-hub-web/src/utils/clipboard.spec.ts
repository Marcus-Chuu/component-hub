// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { copyText } from './clipboard'

const originalClipboard = Object.getOwnPropertyDescriptor(navigator, 'clipboard')
const originalSecure = Object.getOwnPropertyDescriptor(window, 'isSecureContext')

function setClipboard(value: unknown) {
  Object.defineProperty(navigator, 'clipboard', { value, configurable: true })
}

function setSecure(value: boolean) {
  Object.defineProperty(window, 'isSecureContext', { value, configurable: true })
}

describe('copyText', () => {
  beforeEach(() => {
    vi.restoreAllMocks()
  })

  afterEach(() => {
    if (originalClipboard) Object.defineProperty(navigator, 'clipboard', originalClipboard)
    else setClipboard(undefined)
    if (originalSecure) Object.defineProperty(window, 'isSecureContext', originalSecure)
  })

  it('uses the clipboard api in a secure context', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    setClipboard({ writeText })
    setSecure(true)
    expect(await copyText('示例代码')).toBe(true)
    expect(writeText).toHaveBeenCalledWith('示例代码')
  })

  it('falls back to execCommand when the clipboard api is unavailable', async () => {
    // 局域网 IP + http 属于非安全上下文：navigator.clipboard 为 undefined
    setClipboard(undefined)
    setSecure(false)
    const execCommand = vi.fn().mockReturnValue(true)
    Object.defineProperty(document, 'execCommand', { value: execCommand, configurable: true })

    expect(await copyText('示例代码')).toBe(true)
    expect(execCommand).toHaveBeenCalledWith('copy')
    // 临时 textarea 不能留在页面上
    expect(document.querySelectorAll('textarea')).toHaveLength(0)
  })

  it('falls back when the clipboard api rejects, and reports failure honestly', async () => {
    setClipboard({ writeText: vi.fn().mockRejectedValue(new Error('denied')) })
    setSecure(true)
    const execCommand = vi.fn().mockReturnValue(true)
    Object.defineProperty(document, 'execCommand', { value: execCommand, configurable: true })
    expect(await copyText('示例代码')).toBe(true)
    expect(execCommand).toHaveBeenCalled()

    execCommand.mockReturnValue(false)
    expect(await copyText('示例代码')).toBe(false)
  })

  it('does nothing for empty text', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined)
    setClipboard({ writeText })
    setSecure(true)
    expect(await copyText('')).toBe(false)
    expect(writeText).not.toHaveBeenCalled()
  })
})
