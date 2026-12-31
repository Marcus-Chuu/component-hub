'use strict'
// Runs only in the explicitly trusted, low-privilege build environment. No repository
// webpack/vite config, npm lifecycle scripts, Less plugins or inline JS are executed.
const fs = require('node:fs')
const path = require('node:path')
const { createRequire } = require('node:module')
const input = JSON.parse(fs.readFileSync(0, 'utf8'))
const root = fs.realpathSync(input.repository)
const result = { files: {}, warnings: [] }
const PREFIX = '/* component-hub:compiled-css */\n'
const within = (base, file) => { const relative = path.relative(base, file); return relative === '' || (!relative.startsWith('..' + path.sep) && relative !== '..' && !path.isAbsolute(relative)) }
const safe = file => {
  if (!fs.existsSync(file) || !fs.statSync(file).isFile()) return null
  const real = fs.realpathSync(file)
  if (!within(root, real)) throw new Error('样式导入越出仓库：' + file)
  if (fs.statSync(real).size > 1024 * 1024) throw new Error('样式文件超过 1MB：' + file)
  return real
}
function dependency(name, owner) {
  const directories = input.toolDirectory ? [input.toolDirectory, owner] : [owner]
  for (const directory of directories) {
    try { return createRequire(path.join(directory, 'package.json'))(name) }
    catch (error) { if (error.code !== 'MODULE_NOT_FOUND') throw error }
  }
  throw new Error(`缺少 ${name} 编译器；请安装 config/preview-style-tools 并配置 style-tool-directory（旧 node-sass 不能作为浏览器编译器）`)
}
function variants(file, syntax, fromImport) {
  const extension = path.extname(file)
  const extensions = extension ? [''] : syntax === 'less' ? ['.less', '.css'] : ['.scss', '.sass', '.css']
  const candidates = []
  for (const suffix of extensions) {
    const full = file + suffix
    const partial = path.join(path.dirname(full), '_' + path.basename(full))
    if (fromImport && syntax !== 'less') {
      const ext = path.extname(full)
      candidates.push(full.slice(0, -ext.length) + '.import' + ext, partial.slice(0, -ext.length) + '.import' + ext)
    }
    candidates.push(full)
    if (syntax !== 'less') candidates.push(partial)
  }
  if (!extension) for (const suffix of extensions) candidates.push(path.join(file, 'index' + suffix), path.join(file, '_index' + suffix))
  return candidates
}
function resolveStyle(request, from, syntax, fromImport = false) {
  let raw = request.replace(/^~/, '').replace(/\\/g, '/')
  if (/^(?:[a-z][\w+.-]*:|\/\/|\/)/i.test(raw) || path.isAbsolute(raw)) throw new Error('禁止样式读取绝对路径或外部 URL：' + raw)
  const bases = []
  const aliases = Object.entries({ '@': 'src', ...(input.aliases || {}) }).sort(([a], [b]) => b.length - a.length)
  const alias = aliases.find(([prefix]) => raw === prefix || raw.startsWith(prefix.endsWith('/') ? prefix : prefix + '/'))
  if (alias) bases.push(path.resolve(root, alias[1], raw.slice(alias[0].length).replace(/^\//, '')))
  else {
    bases.push(path.resolve(path.dirname(from), raw))
    if (!raw.startsWith('.')) for (let cursor = path.dirname(from); within(root, cursor); cursor = path.dirname(cursor)) {
      bases.push(path.join(cursor, 'node_modules', raw))
      if (cursor === root) break
    }
  }
  for (const base of bases) {
    if (!within(root, base)) throw new Error('样式导入越出仓库：' + raw)
    const matches = variants(base, syntax, fromImport).map(safe).filter(Boolean)
    // Follow Sass's ambiguity rule rather than picking an arbitrary .scss/.sass variant.
    if (matches.length > 1 && syntax !== 'less') throw new Error('样式导入匹配多个文件：' + raw)
    if (matches.length) return matches[0]
  }
  throw new Error('没有找到关联样式：' + raw + '（来源 ' + path.relative(root, from) + '）')
}
const styleUrl = file => new URL('preview:/' + path.relative(root, file).split(path.sep).map(encodeURIComponent).join('/'))
const urlFile = url => {
  if (url.protocol !== 'preview:') throw new Error('非法样式 URL')
  const file = path.resolve(root, decodeURIComponent(url.pathname).replace(/^\//, ''))
  if (!within(root, file)) throw new Error('样式路径越出仓库')
  return file
}
async function compile(code, syntax, filename, owner) {
  const prefix = (input.additionalData || {})[syntax] || ''
  code = prefix + (prefix ? '\n' : '') + code
  if (syntax === 'scss' || syntax === 'sass') {
    const sass = dependency('sass', owner)
    if (typeof sass.compileString !== 'function') throw new Error('需要提供 compileString 的 Dart Sass 编译器，请配置受控 style-tool-directory')
    const output = sass.compileString(code, {
      syntax: syntax === 'sass' ? 'indented' : 'scss', url: styleUrl(filename), style: 'expanded',
      logger: { warn: message => process.stderr.write('Sass: ' + message + '\n'), debug() {} },
      importers: [{
        canonicalize(request, context) {
          const from = context.containingUrl ? urlFile(context.containingUrl) : filename
          return styleUrl(resolveStyle(request, from, syntax, context.fromImport))
        },
        load(url) { const file = safe(urlFile(url)); if (!file) throw new Error('样式文件不存在'); return { contents: fs.readFileSync(file, 'utf8'), syntax: file.endsWith('.sass') ? 'indented' : file.endsWith('.css') ? 'css' : 'scss' } },
      }],
    })
    return output.css
  }
  if (syntax === 'less') {
    // Never allow Less JS or @plugin to execute untrusted repository code.
    if (/@plugin\b/i.test(code)) throw new Error('预览禁止 Less @plugin，请提供不依赖可执行插件的样式')
    const less = dependency('less', owner)
    class RepositoryFileManager extends less.FileManager {
      supports() { return true }
      supportsSync() { return true }
      loadFileSync(request, directory) {
        try {
          const filename = resolveStyle(request, path.join(directory, '_import.less'), 'less')
          const contents = fs.readFileSync(filename, 'utf8')
          if (/@plugin\b/i.test(contents)) throw new Error('预览禁止 Less @plugin')
          return { filename, contents }
        } catch (error) { return { error } }
      }
      loadFile(request, directory) {
        const file = this.loadFileSync(request, directory)
        return file.error ? Promise.reject(file.error) : Promise.resolve(file)
      }
    }
    const output = await less.render(code, { filename, javascriptEnabled: false, disablePluginRule: true,
      plugins: [{ install: (_, manager) => manager.addFileManager(new RepositoryFileManager()) }] })
    return output.css
  }
  if (syntax === 'css') return code
  throw new Error('暂不支持 ' + syntax + ' 预处理器；请提供 CSS 或独立预览样式')
}
function cleanAttributes(opening) {
  return opening.replace(/\s+(?:lang|src)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '')
}
async function sfc(job) {
  let parser
  try { parser = dependency('@vue/compiler-sfc', job.packageDirectory) }
  catch (error) {
    // Vue 2.6 repositories can use their own SFC parser when the controlled toolchain is absent.
    try { parser = { parse: source => ({ descriptor: dependency('vue-template-compiler', job.packageDirectory).parseComponent(source, { pad: false }) }) } }
    catch { throw error }
  }
  const parsed = parser.parse(job.source, { filename: job.key })
  const edits = []
  for (const [index, block] of (parsed.descriptor.styles || []).entries()) {
    const syntax = (block.lang || block.attrs?.lang || 'css').toLowerCase()
    const external = block.src || block.attrs?.src
    if (syntax === 'css' && !external) continue
    try {
      const filename = path.resolve(root, job.key)
      const actual = external ? resolveStyle(external, filename, syntax) : filename
      const code = external ? fs.readFileSync(actual, 'utf8') : block.content
      const css = await compile(code, syntax, actual, job.packageDirectory)
      if (Buffer.byteLength(css) > input.maxBytes) throw new Error('单个样式编译产物超出大小限制')
      const start = block.loc ? block.loc.start.offset : block.start
      const end = block.loc ? block.loc.end.offset : block.end
      const openingStart = job.source.lastIndexOf('<style', start)
      const openingEnd = job.source.indexOf('>', openingStart) + 1
      if (openingStart < 0 || openingEnd <= openingStart || end < start) throw new Error('无法定位 SFC style 块')
      const opening = cleanAttributes(job.source.slice(openingStart, openingEnd))
      const selfClosing = /\/\s*>$/.test(opening)
      edits.push({ start: openingStart, end: selfClosing ? openingEnd : end,
        text: (selfClosing ? opening.replace(/\/\s*>$/, '>') : opening) + css + (selfClosing ? '</style>' : '') })
    } catch (error) {
      result.warnings.push(`${job.key} style[${index}] (${syntax}) 编译失败：${error.message}；未编译样式将在浏览器跳过，不阻断组件逻辑。`)
    }
  }
  let source = job.source
  for (const edit of edits.sort((a, b) => b.start - a.start)) source = source.slice(0, edit.start) + edit.text + source.slice(edit.end)
  return source
}
module.exports = { compile, input, root, within, dependency }
if (require.main === module) (async () => {
  for (const job of input.jobs) {
    try {
      const filename = path.resolve(root, job.key)
      if (!within(root, filename)) throw new Error('入口超出仓库')
      result.files[job.key] = job.key.endsWith('.vue') ? await sfc(job)
        : PREFIX + await compile(job.source, path.extname(job.key).slice(1), filename, job.packageDirectory)
    } catch (error) { result.warnings.push(`${job.key} 样式编译失败：${error.message}；浏览器将跳过未编译样式。`) }
  }
  result.warnings.forEach(message => process.stderr.write(message + '\n'))
  process.stdout.write(JSON.stringify(result))
})().catch(error => { process.stderr.write(String(error.stack || error)); process.exitCode = 1 })
