// Only esbuild and the platform style compiler run here. Never load project build plugins.
'use strict'
const fs = require('node:fs')
const path = require('node:path')
const { createRequire } = require('node:module')
const { compile, input, root, within, dependency } = require('./style-compiler.cjs')
const owner = input.owner
const local = createRequire(path.join(owner, 'package.json'))
const esbuild = dependency('esbuild', owner)

async function build() {
  const entry = path.resolve(root, input.entry)
  if (!within(root, fs.realpathSync(entry))) throw new Error('组件入口超出工作区')
  const aliases = {}
  for (const [key, value] of Object.entries({ '@': 'src', ...input.aliases })) {
    const target = path.resolve(root, value)
    if (within(root, target)) aliases[key.replace(/\/$/, '')] = target
  }
  let modern = false
  try { modern = within(root, local.resolve('react-dom/client')) } catch {}
  const exported = path.basename(entry).replace(/\.[^.]+$/, '')
  const source = `
    import * as React from 'react'
    import * as DOM from '${modern ? 'react-dom/client' : 'react-dom'}'
    import * as mod from ${JSON.stringify(entry)}
    const target = mod.default || mod[${JSON.stringify(exported)}] ||
      Object.entries(mod).find(([key, value]) => /^[A-Z]/.test(key) && (typeof value === 'function' || value?.$$typeof))?.[1]
    if (!target) throw new Error('没有找到可渲染的 React 导出，请提供默认导出或具名组件')
    let app
    export function render(element, props) {
      const node = React.createElement(target, props)
      ${modern ? 'if (!app) app = DOM.createRoot(element); app.render(node)' : 'DOM.render(node, element)'}
    }
    export function destroy(element) { ${modern ? 'if (app) app.unmount(); app = null' : 'DOM.unmountComponentAtNode(element)'} }
  `
  const output = await esbuild.build({
    absWorkingDir: owner, stdin: { contents: source, resolveDir: owner, sourcefile: 'preview.jsx', loader: 'jsx' },
    bundle: true, write: false, format: 'iife', globalName: 'ComponentHubReact', platform: 'browser',
    outfile: 'preview.js', alias: aliases, minify: true, target: 'es2020', logLevel: 'silent',
    jsx: 'automatic', define: { 'process.env.NODE_ENV': '"production"' },
    loader: Object.fromEntries(['.png','.jpg','.jpeg','.svg','.gif','.webp','.woff','.woff2','.ttf','.ico'].map(ext => [ext, 'dataurl'])),
    plugins: [{ name: 'preview-files', setup(builder) {
      builder.onLoad({ filter: /.*/ }, async args => {
        const file = fs.realpathSync(args.path)
        if (!within(root, file)) throw new Error('依赖超出预览副本')
        if (!/\.(scss|sass|less|css)$/.test(file)) return
        const syntax = path.extname(file).slice(1)
        const contents = await compile(fs.readFileSync(file, 'utf8'), syntax, file, owner)
        return { contents, loader: /\.module\.\w+$/.test(file) ? 'local-css' : 'css', resolveDir: path.dirname(file) }
      })
    } }],
  })
  if (output.outputFiles.reduce((n, file) => n + file.contents.length, 0) > input.maxBytes) throw new Error('构建产物体积超限')
  const text = suffix => output.outputFiles.find(file => file.path.endsWith(suffix))?.text || ''
  process.stdout.write(JSON.stringify({ js: text('.js'), css: text('.css') }))
}
build().catch(error => { process.stderr.write(String(error.message || error)); process.exitCode = 1 })
