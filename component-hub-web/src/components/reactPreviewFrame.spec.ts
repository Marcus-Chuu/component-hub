// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { JSDOM } from 'jsdom'
import { reactPreviewFrame } from './reactPreviewFrame'

describe('React preview iframe', () => {
  it('mounts compiled output, forwards props and replaces styles on reload', () => {
    const dom = new JSDOM(reactPreviewFrame, { runScripts: 'dangerously' })
    try {
      const win = dom.window
      const render = (label: string, css?: string) => {
        const files = {
          '__preview_react__.js': 'const ComponentHubReact = {render: (root,p) => root.textContent = p.label, destroy: root => root.replaceChildren()}',
          '__preview_react__.css': css,
        }
        win.dispatchEvent(new win.MessageEvent('message', { source: win as unknown as Window, data: {
          source: 'component-hub-preview-host', type: 'render', renderId: 1, componentProps: { label },
          preview: css ? { files } : undefined,
        } }))
      }
      render('首次加载', '.label{color:red}')
      expect(win.document.getElementById('root')?.textContent).toBe('首次加载')
      render('参数已更新')
      expect(win.document.getElementById('root')?.textContent).toBe('参数已更新')
      render('重新载入', '.label{color:blue}')
      expect(win.document.getElementById('component-style')?.textContent).toBe('.label{color:blue}')
    } finally { dom.window.close() }
  })
})
