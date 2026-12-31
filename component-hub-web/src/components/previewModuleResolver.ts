/**
 * 整个解析器工厂是封闭作用域。整体序列化后，压缩器对声明和引用的重命名保持一致。
 * 不可引用工厂之外的运行期变量，也不可单独序列化内部函数。
 */
function createPreviewResolver() {
/** 可在沙箱里按源码编译的扩展名，顺序即查找优先级 */
const PREVIEW_CODE_EXTENSIONS = [
  '.vue', '.ts', '.tsx', '.js', '.jsx', '.mjs', '.cjs', '.json', '.css', '.scss', '.less', '.sass',
]

/** 静态资源扩展名：运行时按空模块处理，缺失也不报错 */
const PREVIEW_ASSET_EXTENSIONS = [
  '.svg', '.png', '.jpg', '.jpeg', '.gif', '.webp', '.ico', '.bmp', '.avif',
  '.woff', '.woff2', '.ttf', '.eot', '.otf', '.mp3', '.wav', '.mp4', '.webm', '.pdf',
]

/** 沙箱已预置的运行时模块（由 moduleCache 提供） */
const PREVIEW_VENDOR_MODULES = ['vue', 'element-plus', 'element-ui']

/** 去掉查询串、哈希、反斜杠与前导 ./ */
const previewNormalizeRequest = (value: string) => String(value || '')
  .replace(/\\/g, '/')
  .split('?')[0]
  .split('#')[0]
  .replace(/^\.\//, '')
  .replace(/^\//, '')
  .trim()

/** 判断依赖声明是否指向样式、图片、字体等资源 */
const previewIsAssetRequest = (value: string) => {
  const raw = String(value || '').toLowerCase()
  if (/\?(raw|url|inline|worker|component)(&|=|$)/.test(raw)) return true
  const path = raw.split('?')[0].split('#')[0]
  return PREVIEW_ASSET_EXTENSIONS.some((extension) => path.endsWith(extension))
}

/** 判断预览包内的文件是否需要按源码编译 */
const previewIsCodeFile = (key: string) => PREVIEW_CODE_EXTENSIONS
  .some((extension) => String(key).toLowerCase().endsWith(extension))

/** 带源码扩展名的文件声明；样式与静态资源不在此列，它们缺失时按空模块降级 */
const PREVIEW_SOURCE_EXTENSIONS = ['.vue', '.ts', '.tsx', '.js', '.jsx', '.mjs', '.cjs', '.json']

/** 判断请求是否明确带源码扩展名 */
const previewHasSourceExtension = (value: string) => {
  const clean = String(value || '').toLowerCase()
  return PREVIEW_SOURCE_EXTENSIONS.some((extension) => clean.endsWith(extension))
}

/**
 * 判断声明是否为不带目录的裸源码文件名。
 * 示例注入在沙箱根目录（example-1.vue），loader 会把它内部的 ./HubButton.vue
 * 解析成 HubButton.vue，此时不能按外部包名去沙箱依赖里找。
 */
const previewIsBareSourceRequest = (value: string) => {
  const clean = String(value || '')
  if (!clean || clean.indexOf('/') >= 0) return false
  return previewHasSourceExtension(clean)
}

/** 判断是否是可以直接注入 iframe 的原生样式 */
const previewIsPlainStyle = (key: string) => String(key).toLowerCase().endsWith('.css')

/** 判断是否需要构建期预处理的样式 */
const previewIsPreprocessedStyle = (key: string) => {
  const lower = String(key).toLowerCase()
  return lower.endsWith('.scss') || lower.endsWith('.less') || lower.endsWith('.sass')
}

/** 判断请求是否指向样式文件：样式缺失只影响外观，不该让整个预览失败 */
const previewIsStyleRequest = (value: string) => {
  const lower = String(value || '').toLowerCase()
  return lower.endsWith('.css') || lower.endsWith('.scss') || lower.endsWith('.less') || lower.endsWith('.sass')
}

/** 判断是否为沙箱编译器无法处理的模块类型 */
const previewIsUnsupportedModule = (key: string) => {
  const lower = String(key).toLowerCase()
  return lower.endsWith('.tsx') || lower.endsWith('.jsx') || lower.endsWith('.cjs')
}

/** 样式预处理器模块名，SFC 的 lang="scss" 会以这些名字请求依赖 */
const previewIsPreprocessorName = (value: string) => {
  const clean = String(value || '').toLowerCase()
  return clean === 'scss' || clean === 'sass' || clean === 'less' || clean === 'stylus' || clean === 'styl' || clean === 'postcss'
}

const PREVIEW_COMPILED_CSS = '/* component-hub:compiled-css */'
/** Do not let the browser compiler invoke unavailable Node Sass/Less/Stylus APIs.
 * Walk top-level SFC blocks, skipping script literals and nested template blocks.
 * Server-compiled styles have no lang/src; legacy bundles degrade with an explicit note.
 */
const previewPrepareSfcStyles = (source: string, entry: string, files: Record<string, string>, notes: string[]) => {
  const opening = /<!--[\s\S]*?-->|<([a-z][\w-]*)\b(?:[^"'<>]|"[^"]*"|'[^']*')*>/gi
  const edits: Array<{ start: number; end: number; text: string }> = []
  let match: RegExpExecArray | null
  while ((match = opening.exec(source))) {
    if (match[0].startsWith('<!--')) continue
    const tag = match[1]!.toLowerCase()
    const selfClosing = /\/\s*>$/.test(match[0])
    let endStart = opening.lastIndex
    let end = opening.lastIndex
    if (!selfClosing) {
      const closing = new RegExp(`<!--[\\s\\S]*?-->|<\\/?${tag}\\b(?:[^"'<>]|"[^"]*"|'[^']*')*>`, 'gi')
      closing.lastIndex = opening.lastIndex
      let depth = 1
      let token: RegExpExecArray | null
      while ((token = closing.exec(source))) {
        if (token[0].startsWith('<!--')) continue
        if (token[0].startsWith('</')) depth--
        else if (tag === 'template' && !/\/\s*>$/.test(token[0])) depth++
        if (depth === 0) { endStart = token.index; end = closing.lastIndex; break }
      }
      if (depth !== 0) break // Leave malformed SFCs to the real compiler's diagnostics.
    }
    if (tag === 'style') {
      const attribute = (name: string) => {
        const value = new RegExp(`\\s${name}\\s*=\\s*(?:"([^"]*)"|'([^']*)'|([^\\s>]+))`, 'i').exec(match![0])
        return value ? (value[1] ?? value[2] ?? value[3] ?? '') : ''
      }
      const lang = attribute('lang').toLowerCase()
      const src = attribute('src')
      if (src || (lang && lang !== 'css')) {
        let css = ''
        if (src) {
          const request = src.startsWith('.') ? previewResolveRelative(entry, src) : src
          const key = previewFindKey(files, request)
          if (key && (previewIsPlainStyle(key) || String(files[key]).startsWith(PREVIEW_COMPILED_CSS))) css = String(files[key])
          else previewNote(notes, `${entry} style src="${src}"（关联样式未编译或缺失，已跳过；重新解析或检查服务端样式编译日志）`)
        } else previewNote(notes, `${entry} style lang="${lang}"（服务端未生成 CSS，已跳过该样式块；重新解析并检查 Sass/Less 编译器与全局变量配置，组件逻辑继续运行）`)
        const head = match[0].replace(/\s+(?:lang|src)\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi, '').replace(/\/\s*>$/, '>')
        edits.push({ start: match.index, end, text: head + css + '</style>' })
      }
    }
    opening.lastIndex = end
  }
  let output = source
  for (const edit of edits.reverse()) output = output.slice(0, edit.start) + edit.text + output.slice(edit.end)
  return output
}

/** 按文件路径推断沙箱编译器支持的模块类型：沙箱把 .js 当脚本解析，因此统一按 ESM 交给编译器 */
const previewModuleType = (key: string) => {
  const lower = String(key).toLowerCase()
  if (lower.endsWith('.vue')) return '.vue'
  if (lower.endsWith('.ts')) return '.ts'
  return '.mjs'
}

/** 构造沙箱编译器可消费的模块：type 决定编译器分支，content 是模块源码 */
const previewModule = (type: string, content: string) => ({
  type: type,
  getContentData: () => Promise.resolve(content),
})

/** 收集一次渲染中出现的降级说明，去重后交给预览范围提示 */
const previewNote = (notes: string[], message: string) => {
  if (!notes || notes.indexOf(message) >= 0) return
  notes.push(message)
}

/** 把样式内容注入沙箱 head，返回空模块 */
const previewInjectStyle = (key: string, content: string) => {
  if (typeof document === 'undefined' || !document.head) return
  const node = document.createElement('style')
  node.setAttribute('data-preview-style', key)
  node.textContent = content
  document.head.appendChild(node)
}

/** 按引用方路径计算相对依赖的候选路径 */
const previewResolveRelative = (from: string, request: string) => {
  const segments = previewNormalizeRequest(from).split('/')
  const parts = segments.slice(0, Math.max(segments.length - 1, 0))
  previewNormalizeRequest(request).split('/').forEach((part) => {
    if (!part || part === '.') return
    if (part === '..') {
      parts.pop()
      return
    }
    parts.push(part)
  })
  return parts.join('/')
}

/** 生成候选路径的扩展名与 index 变体 */
const previewVariants = (base: string) => {
  const variants = [base]
  PREVIEW_CODE_EXTENSIONS.forEach((extension) => variants.push(base + extension))
  PREVIEW_CODE_EXTENSIONS.forEach((extension) => variants.push(base + '/index' + extension))
  return variants
}

/** 在预览包内按路径尾部唯一匹配，用于仓库自定义别名（绝不匹配包外文件） */
const previewMatchSuffix = (files: Record<string, string>, tail: string) => {
  const keys = Object.keys(files)
  const variants = previewVariants(tail)
  for (const variant of variants) {
    const matches = keys.filter((key) => key === variant || key.endsWith('/' + variant))
    if (matches.length === 1) return matches[0]
  }
  return null
}

/** 提取当前组件入口的名称别名，用于把示例中的简化引用映射回真实组件入口 */
const previewTargetAliasMatched = (clean: string, targetHint?: { componentEntry?: string; componentCode?: string }) => {
  if (!targetHint || !targetHint.componentEntry) return false
  const entry = previewNormalizeRequest(targetHint.componentEntry)
  const entryParts = entry.split('/').filter(Boolean)
  const lastPart = entryParts[entryParts.length - 1] || ''
  const entryStem = lastPart.replace(/\.[^.]+$/, '')
  const folderName = entryStem.toLowerCase() === 'index' && entryParts.length >= 2
    ? entryParts[entryParts.length - 2]!
    : entryStem
  const aliases = [targetHint.componentCode, folderName, entryStem]
    .map((item) => previewPlainText(String(item || '')))
    .filter(Boolean)
  if (!aliases.length) return false
  const stripped = clean
    .replace(/\/index\.[^/.]+$/i, '')
    .replace(/\.[^/.]+$/i, '')
  const reqTail = previewPlainText(stripped.split('/').pop() || '')
  return Boolean(reqTail) && aliases.indexOf(reqTail) >= 0
}

/** 在预览包内查找依赖对应的文件 */
const previewFindKey = (
  files: Record<string, string>,
  request: string,
  targetHint?: { componentEntry?: string; componentCode?: string }
) => {
  const clean = previewNormalizeRequest(request)
  if (!clean) return null
  const candidates: string[] = []
  const push = (value: string) => {
    if (value && candidates.indexOf(value) < 0) candidates.push(value)
  }
  push(clean)
  if (clean.startsWith('@/') || clean.startsWith('~/')) {
    push('src/' + clean.slice(2))
    push(clean.slice(2))
  }
  for (const candidate of candidates) {
    for (const variant of previewVariants(candidate)) {
      if (Object.prototype.hasOwnProperty.call(files, variant)) return variant
    }
  }
  // 示例可能写作 ./HubButton.vue 或 ./components/HubButton/index.vue，按包内唯一尾部匹配补齐
  if (previewIsBareSourceRequest(clean) || (clean.indexOf('/') >= 0 && previewHasSourceExtension(clean))) {
    const suffixMatch = previewMatchSuffix(files, clean)
    if (suffixMatch) return suffixMatch
  }
  if (clean.startsWith('@') || clean.startsWith('~')) {
    const segments = clean.split('/')
    for (let start = 0; start < segments.length; start++) {
      const match = previewMatchSuffix(files, segments.slice(start).join('/'))
      if (match) return match
    }
  }
  const pkgName = previewPackageName(clean)
  if (clean.indexOf('/') >= 0 && PREVIEW_VENDOR_MODULES.indexOf(pkgName) < 0 && !previewFindVendorFile(files, clean)) {
    const relativePathMatch = previewMatchSuffix(files, clean)
    if (relativePathMatch) return relativePathMatch
  }
  if (targetHint && targetHint.componentEntry && Object.prototype.hasOwnProperty.call(files, targetHint.componentEntry)) {
    const canFallbackToEntry = previewHasSourceExtension(clean)
      || clean.indexOf('/') >= 0
      || (targetHint.componentCode && previewPlainText(clean) === previewPlainText(targetHint.componentCode))
    if (canFallbackToEntry && PREVIEW_VENDOR_MODULES.indexOf(pkgName) < 0 && previewTargetAliasMatched(clean, targetHint)) {
      return targetHint.componentEntry
    }
  }
  return null
}

/** 类型文件不在预览包时的兜底声明：让 defineProps<X>() 之类的用法仍能编译 */
const previewTypeStub = (names: string[]) => names
  .map((name) => `type ${name} = { [key: string]: any };`)
  .join('\n')

/** 去掉表达式里的 TS 类型断言（`row as UserRecord` / `value satisfies X`） */
const previewStripTypeAssertions = (expression: string) => {
  const text = String(expression || '')
  let out = ''
  let quote = ''
  for (let index = 0; index < text.length; index += 1) {
    const char = text[index]
    if (quote) {
      out += char
      if (char === quote && text[index - 1] !== '\\') quote = ''
      continue
    }
    if (char === '"' || char === "'" || char === '`') {
      quote = char
      out += char
      continue
    }
    if (char === ' ' || char === '\n' || char === '\t') {
      const match = text.slice(index).match(/^\s+(?:as|satisfies)\s+[A-Za-z_$][\w$]*(?:\s*<[^<>]*>)?(?:\[\])?/)
      if (match) {
        index += match[0].length - 1
        continue
      }
    }
    out += char
  }
  return out
}

/**
 * 清理 Vue 2 模板中紧邻 v-if 与 v-else(-if) 之间的纯文本占位符。
 * vue-template-compiler 会对这类文本报 "will be ignored" 并令 vue2-sfc-loader 退化为空 render 函数导致白屏。
 */
const previewCleanIfElseText = (source: string) => String(source || '').replace(
  /(<template\b[^>]*>)([\s\S]*)(<\/template>)/i,
  (_all: string, open: string, body: string, close: string) => {
    const cleaned = body.replace(
      /(<\/[a-zA-Z][\w:-]*\s*>|\/>)((?:<!--[\s\S]*?-->|[^<>])*?)(<[a-zA-Z][\w:-]*\b[^>]*\bv-else(?:-if)?(?=[\s=>/]))/g,
      (match: string, prevEnd: string, between: string, nextOpen: string) => {
        const plain = between.replace(/<!--[\s\S]*?-->/g, '')
        if (!plain.trim()) return match
        return prevEnd + '\n' + nextOpen
      },
    )
    return open + cleaned + close
  },
)

/**
 * 去掉模板表达式里的 TS 类型断言。
 * 沙箱模板编译器固定使用 mode:module 且拿不到 expressionPlugins，`{{ row as X }}` 会直接编译失败，
 * 只在插值与指令/绑定属性的取值里处理，避免动到模板文本。
 */
const previewStripTemplateTypeAssertions = (source: string) => String(source || '')
  .replace(/\{\{([\s\S]*?)\}\}/g, (whole: string, expression: string) => '{{' + previewStripTypeAssertions(expression) + '}}')
  .replace(/((?:[:@#]|v-)[\w:.-]*\s*=\s*)(["'])([\s\S]*?)\2/g,
    (whole: string, head: string, quote: string, value: string) => head + quote + previewStripTypeAssertions(value) + quote)

/** 从 import 子句里取出被引入的类型名 */
const previewTypeNames = (clause: string) => String(clause || '')
  .split(',')
  .map((part) => {
    const name = part.trim().split(/\s+as\s+/).pop()
    return name ? name.trim() : ''
  })
  .filter(Boolean)

/** 去掉无法解析的 import type，并把仓库内的类型声明内联进来；找不到关联文件时用宽松类型占位 */
const previewInlineTypeImports = (source: string, entry: string, files: Record<string, string>) => String(source || '')
  // import type { A, B as C } from 'x'
  .replace(/import\s+type\s+\{([^}]*)\}\s+from\s+['"]([^'"]+)['"]\s*;?/g,
    (statement: string, clause: string, request: string) => {
      if (String(request).charAt(0) === '.') {
        const dependency = previewFindKey(files, previewResolveRelative(entry, request))
        if (dependency) {
          return String(files[dependency])
            .replace(/(^|\n)\s*import\s+type[^;\n]*;?/g, '$1')
            .replace(/\bexport\s+(?=(interface|type|enum)\b)/g, '')
        }
      }
      return previewTypeStub(previewTypeNames(clause))
    })
  // import type X from 'x'
  .replace(/import\s+type\s+([A-Za-z_$][\w$]*)\s+from\s+['"]([^'"]+)['"]\s*;?/g,
    (statement: string, name: string, request: string) => previewTypeStub([name]))

/** 提取预览包内出现过的顶层目录，用于区分“仓库内文件缺失”和“外部依赖” */
const previewLocalRoots = (files: Record<string, string>) => {
  const roots: string[] = []
  Object.keys(files).forEach((key) => {
    const root = key.split('/')[0]
    if (root && roots.indexOf(root) < 0) roots.push(root)
  })
  return roots
}

/** 判断依赖声明是否指向仓库内部文件 */
const previewIsLocalRequest = (value: string, files: Record<string, string>) => {
  const raw = String(value || '').trim().replace(/\\/g, '/')
  if (raw.charAt(0) === '.') return true
  // @/ 与 ~/ 是默认别名，走到这里说明包内确实缺这个文件，而不是外部包
  if (raw.startsWith('@/') || raw.startsWith('~/')) return true
  const first = previewNormalizeRequest(raw).split('/')[0]
  return previewLocalRoots(files).indexOf(first) >= 0
}

/** 提取外部包名 */
const previewPackageName = (value: string) => {
  const clean = previewNormalizeRequest(value)
  const parts = clean.split('/')
  if (clean.charAt(0) === '@' && parts.length > 1) return parts[0] + '/' + parts[1]
  return parts[0]
}

/** 服务端打包产物在预览包中的路径，与后端 PreviewVendorBundler.vendorKey 保持一致 */
const previewVendorKey = (specifier: string) => {
  const encoded = previewNormalizeRequest(specifier)
    .replace(/~/g, '~~')
    .replace(/@/g, '~a')
    .replace(/\//g, '~s')
  return '__preview_vendor__/' + encoded + '.mjs'
}

/** 查找依赖对应的服务端打包产物：先按完整声明，再退回整包 */
const previewFindVendorFile = (files: Record<string, string>, specifier: string) => {
  const exact = previewVendorKey(specifier)
  if (Object.prototype.hasOwnProperty.call(files, exact)) return exact
  const packageKey = previewVendorKey(previewPackageName(specifier))
  if (packageKey !== exact && Object.prototype.hasOwnProperty.call(files, packageKey)) return packageKey
  return null
}

/** 沙箱内合成的模块统一使用的类型：.mjs 会被当作 ES 模块编译，.js 只会被当作脚本 */
const PREVIEW_SYNTHETIC_TYPE = '.mjs'

/** 解析沙箱内的单个依赖声明，返回沙箱编译器可消费的模块（type + 源码） */
const previewResolveModule = (
  files: Record<string, string>,
  request: string,
  notes: string[],
  targetHint?: { componentEntry?: string; componentCode?: string }
) => {
  const raw = String(request || '')
  const clean = previewNormalizeRequest(raw)
  if (!clean) throw new Error('无法解析的依赖声明：' + raw)
  if (previewIsPreprocessorName(clean)) throw new Error('浏览器不能执行 ' + clean + ' 预处理器，请在服务端预编译样式后重新解析组件')
  if (previewIsAssetRequest(raw)) return previewModule(PREVIEW_SYNTHETIC_TYPE, 'export default "";')
  const key = previewFindKey(files, raw, targetHint)
  if (key) {
    const source = String(files[key] == null ? '' : files[key])
    if (previewIsPlainStyle(key)) {
      previewInjectStyle(key, source)
      return previewModule(PREVIEW_SYNTHETIC_TYPE, '')
    }
    if (previewIsPreprocessedStyle(key)) {
      if (source.startsWith(PREVIEW_COMPILED_CSS)) previewInjectStyle(key, source)
      else previewNote(notes, key + '（未编译为 CSS，已跳过该样式；重新解析并检查服务端样式编译日志）')
      return previewModule(PREVIEW_SYNTHETIC_TYPE, '')
    }
    if (previewIsAssetRequest(key)) return previewModule(PREVIEW_SYNTHETIC_TYPE, 'export default "";')
    if (key.toLowerCase().endsWith('.json')) return previewModule(PREVIEW_SYNTHETIC_TYPE, 'export default ' + (source.trim() || 'null') + ';')
    if (previewIsUnsupportedModule(key)) {
      throw new Error('当前预览不支持编译关联文件类型：' + key + '；请提供编译后的 JS/ESM 文件，不能用空模块替代运行代码')
    }
    if (previewIsCodeFile(key)) {
      const code = previewInlineTypeImports(source, key, files)
      // 模板表达式里的 TS 断言与 v-if/v-else 间杂散文本会让沙箱模板编译器报错或退化为空渲染
      return previewModule(previewModuleType(key), key.toLowerCase().endsWith('.vue')
        ? previewCleanIfElseText(previewStripTemplateTypeAssertions(previewPrepareSfcStyles(code, key, files, notes))) : code)
    }
    return previewModule(PREVIEW_SYNTHETIC_TYPE, 'export default "";')
  }
  if (previewIsLocalRequest(raw, files)) {
    // 样式缺失只影响外观，组件仍应能渲染
    if (previewIsStyleRequest(clean)) return previewModule(PREVIEW_SYNTHETIC_TYPE, '')
    throw new Error('预览包中没有关联文件：' + clean + '（重新解析组件即可按 import 关系补齐依赖）')
  }
  // 服务端已把企业依赖打包进预览包，直接取用
  const vendor = previewFindVendorFile(files, clean)
  // Load the artifact under its own path, then normalize its actual exports. esbuild
  // cannot statically re-export all keys from a dynamic CommonJS module.exports object.
  if (vendor) return previewModule('.preview-vendor', vendor)
  // Element UI's babel-plugin-component imports lib/button and theme-chalk/button.css.
  // The matching Vue 2 runtime already loads the whole plugin and its CSS from the same origin.
  if (/^element-ui\/.*\.(css|scss)$/.test(clean)) return previewModule(PREVIEW_SYNTHETIC_TYPE, '')
  const elementComponent = /^element-ui\/lib\/([\w-]+)(?:\/index)?(?:\.js)?$/.exec(clean)
  if (elementComponent && elementComponent[1] !== 'index') {
    const name = previewPascalCase(elementComponent[1]!)
    return previewModule(PREVIEW_SYNTHETIC_TYPE, `import ElementUI from 'element-ui'; export default ElementUI[${JSON.stringify(name)}];`)
  }
  if (/^vue\/dist\/vue[^/]*\.js$/.test(clean)) return previewModule(PREVIEW_SYNTHETIC_TYPE, "export * from 'vue'; import Vue from 'vue'; export default Vue;")
  const name = previewPackageName(clean)
  if ((name === 'element-plus' || name === 'element-ui') && clean.endsWith('.css')) return previewModule(PREVIEW_SYNTHETIC_TYPE, '')
  if (PREVIEW_VENDOR_MODULES.indexOf(name) >= 0) throw new Error('预置运行时模块未加载或子模块不受支持：' + clean + '；请检查 Vue 主版本和 preview-vendor 资源是否完整')
  // 源码路径未命中且非外部打包依赖时，明确提示关联文件缺失而非外部依赖 404
  if (previewIsBareSourceRequest(clean) || previewHasSourceExtension(clean)) {
    throw new Error('预览包中没有唯一匹配的关联文件：' + clean + '；请使用明确的相对路径并重新解析组件')
  }
  previewNote(notes, name + '（运行依赖未安装或未打包，不能使用空实现替代真实模块）')
  throw new Error('无法加载运行依赖：' + clean + '。预览包中没有该依赖的构建产物，请检查服务端安装/打包日志；若安装出现 404，请先修复依赖下载地址后重新解析并保存组件。')
}

/** 组件编码转帕斯卡命名 */
const previewPascalCase = (value: string) => String(value || '')
  .split(/[^a-zA-Z0-9]+/)
  .filter(Boolean)
  .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
  .join('')

/** 仅保留字母数字，用于模糊比对 */
const previewPlainText = (value: string) => String(value || '').toLowerCase().replace(/[^a-z0-9]/g, '')


  return { previewFindKey, previewResolveModule, previewResolveRelative, previewPascalCase,
    previewPlainText, previewVendorKey, PREVIEW_VENDOR_MODULES };
}

export const previewResolverPrelude = `const {
  previewFindKey, previewResolveModule, previewResolveRelative, previewPascalCase,
  previewPlainText, previewVendorKey, PREVIEW_VENDOR_MODULES
} = (${String(createPreviewResolver)})();`
