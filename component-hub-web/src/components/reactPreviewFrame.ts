/** 复用动态预览消息协议。产物经 postMessage 传递，绝不拼进宿主 HTML。 */
function installReactFrame() {
  const root = document.getElementById('root')!
  const css = document.getElementById('component-style')!
  let view: { render: (root: HTMLElement, props: Record<string, unknown>) => void; destroy: (root: HTMLElement) => void } | undefined
  let renderId = 0
  let failed = false
  const send = (type: string, data: Record<string, unknown> = {}) =>
    parent.postMessage({ source: 'component-hub-preview-runtime', type, renderId, ...data }, '*')
  const fail = (error: any) => {
    failed = true
    send('error', { message: '[React] ' + String(error?.message || error).slice(0, 1500) })
  }
  const resize = () => send('resize', { height: document.body.scrollHeight })
  window.addEventListener('error', event => fail(event.error || event.message))
  window.addEventListener('unhandledrejection', event => fail(event.reason))
  if (window.ResizeObserver) new ResizeObserver(resize).observe(root)
  window.addEventListener('message', event => {
    const data = event.data
    if (event.source !== parent || data?.source !== 'component-hub-preview-host' || data.type !== 'render') return
    renderId = data.renderId
    failed = false
    try {
      if (data.preview) {
        view?.destroy(root)
        view = undefined
        root.replaceChildren()
        const files = data.preview.files
        const code = files['__preview_react__.js']
        css.textContent = files['__preview_react__.css'] || ''
        if (!code) throw new Error(data.preview.warnings?.find((item: string) => item.includes('失败')) || '缺少 React 构建产物，请重新解析并保存组件')
        view = new Function(code + '\nreturn ComponentHubReact')()
      }
      if (!view) throw new Error('React 组件尚未加载')
      const props = { ...data.componentProps }
      if (data.slots?.default && props.children === undefined) props.children = data.slots.default
      for (const name of data.events || []) {
        const key = /^on[A-Z]/.test(name) ? name : 'on' + name.charAt(0).toUpperCase() + name.slice(1)
        props[key] = (...args: any[]) => {
          let payload = ''
          try { payload = JSON.stringify(args.map(arg => arg?.nativeEvent ? { type: arg.type, value: arg.target?.value } : arg)).slice(0, 2000) }
          catch { payload = '事件已触发' }
          send('event', { name, payload })
        }
      }
      view.render(root, props)
      setTimeout(() => {
        if (renderId === data.renderId && !failed) { send('rendered'); resize() }
      }, 50)
    } catch (error) { fail(error) }
  })
  send('ready')
}

export const reactPreviewFrame = `<!doctype html><html><head><meta charset="utf-8">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'">
<style>body{padding:24px;margin:0;font:14px/1.5 system-ui,'Microsoft YaHei',sans-serif;color:#1d2538}*{box-sizing:border-box}</style>
<style id="component-style"></style></head><body><div id="root"></div><script>(` + String(installReactFrame) + `)();<\/script></body></html>`
