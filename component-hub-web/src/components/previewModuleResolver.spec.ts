// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { previewResolverPrelude } from './previewModuleResolver'

interface PreviewModule {
  type: string
  getContentData: (binary?: boolean) => Promise<string>
}

interface PreviewRuntime {
  previewFindKey: (
    files: Record<string, string>,
    request: string,
    targetHint?: { componentEntry?: string; componentCode?: string }
  ) => string | null
  previewResolveModule: (
    files: Record<string, string>,
    request: string,
    notes: string[],
    targetHint?: { componentEntry?: string; componentCode?: string }
  ) => PreviewModule
  previewResolveRelative: (from: string, request: string) => string
  previewVendorKey: (specifier: string) => string
  previewPascalCase: (value: string) => string
  PREVIEW_VENDOR_MODULES: string[]
}

const files: Record<string, string> = {
  'src/components/Button/index.vue': '<template><button><slot /></button></template>',
  'src/components/Button/types.ts': 'export interface ButtonProps { label: string }',
  'src/components/Button/index.css': '.button { color: red; }',
  'src/components/Button/index.scss': '.button { color: red; }',
  'src/hooks/useClick.ts': 'export const useClick = () => undefined',
  'src/data/options.json': '{"a":1}',
  'packages/ui/src/Card.ts': 'export const Card = {}',
}

/** 直接求值序列化后的运行时片段，保证被测代码就是进 iframe 的那份 */
function loadRuntime(): PreviewRuntime {
  return new Function(`${previewResolverPrelude}
    return { previewFindKey, previewResolveModule, previewResolveRelative, previewPascalCase, previewVendorKey, PREVIEW_VENDOR_MODULES };`)() as PreviewRuntime
}

async function resolve(runtime: PreviewRuntime, request: string, notes: string[], scope: Record<string, string> = files) {
  const module = runtime.previewResolveModule(scope, request, notes)
  return { type: module.type, content: await module.getContentData() }
}

describe('previewModuleResolver', () => {
  it('evaluates the serialized prelude without module scope references', () => {
    const runtime = loadRuntime()
    expect(runtime.PREVIEW_VENDOR_MODULES).toEqual(['vue', 'element-plus', 'element-ui'])
    expect(runtime.previewPascalCase('nbcb-button')).toBe('NbcbButton')
  })

  it('resolves the paths the loader hands over, with extension and index completion', () => {
    const runtime = loadRuntime()
    // vue3-sfc-loader 会先用 pathResolve 拼好相对路径，getFile 拿到的是仓库相对路径
    expect(runtime.previewFindKey(files, 'src/components/Button')).toBe('src/components/Button/index.vue')
    expect(runtime.previewFindKey(files, 'src/components/Button/types')).toBe('src/components/Button/types.ts')
    expect(runtime.previewFindKey(files, 'src/components/Button/types.ts')).toBe('src/components/Button/types.ts')
    expect(runtime.previewFindKey(files, 'src/hooks/useClick')).toBe('src/hooks/useClick.ts')
    expect(runtime.previewFindKey(files, 'src/hooks/useMissing')).toBeNull()
  })

  it('maps the default @ and ~ aliases, and custom aliases only inside the package', () => {
    const runtime = loadRuntime()
    expect(runtime.previewFindKey(files, '@/hooks/useClick')).toBe('src/hooks/useClick.ts')
    expect(runtime.previewFindKey(files, '~/data/options')).toBe('src/data/options.json')
    expect(runtime.previewFindKey(files, '@components/Button')).toBe('src/components/Button/index.vue')
    expect(runtime.previewFindKey(files, '@ui/Card')).toBe('packages/ui/src/Card.ts')
    expect(runtime.previewFindKey(files, '@scope/unknown')).toBeNull()
  })

  it('does not guess when a suffix match would be ambiguous', () => {
    const runtime = loadRuntime()
    const ambiguous = {
      'src/a/Card.vue': '<template><div>a</div></template>',
      'src/b/Card.vue': '<template><div>b</div></template>',
    }
    expect(runtime.previewFindKey(ambiguous, '@x/Card')).toBeNull()
    expect(runtime.previewFindKey(ambiguous, '@x/b/Card')).toBe('src/b/Card.vue')
  })

  it('injects styles and stubs assets or query imports instead of failing', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    expect(await resolve(runtime, 'src/components/Button/index.css', notes)).toEqual({ type: '.mjs', content: '' })
    expect(await resolve(runtime, 'src/components/Button/index.scss', notes)).toEqual({ type: '.mjs', content: '' })
    expect(await resolve(runtime, 'src/assets/logo.svg?url', notes)).toEqual({ type: '.mjs', content: 'export default "";' })
    expect(await resolve(runtime, 'src/data/raw.txt?raw', notes)).toEqual({ type: '.mjs', content: 'export default "";' })
    // An empty preprocessor object triggers renderSync errors; fail explicitly if this guard is bypassed.
    expect(() => runtime.previewResolveModule(files, 'scss', notes)).toThrow('服务端预编译')
    expect(document.querySelectorAll('style[data-preview-style]')).toHaveLength(1)
    expect(notes).toHaveLength(1)
    expect(notes[0]).toContain('index.scss')
  })

  it('skips uncompiled inline SCSS but preserves scoped CSS and style-like script strings', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const source = `<template><div><template v-if="true"><span>内容</span></template></div></template>
<script>const sample = '<style lang="scss">$x: red;</style>'; export default { data() { return { sample } } }</script>
<style lang="scss" scoped>$x: red; .box { color: $x; }</style><style scoped>.box { margin: 2px; }</style>`
    const module = await resolve(runtime, 'Test.vue', notes, { 'Test.vue': source })
    expect(module.content).toContain(`const sample = '<style lang="scss">$x: red;</style>'`)
    expect(module.content).toContain('<style scoped></style>')
    expect(module.content).toContain('<style scoped>.box { margin: 2px; }</style>')
    expect(notes).toHaveLength(1)
    expect(notes[0]).toContain('已跳过')
  })

  it('injects marked server CSS under legacy extensions and inlines external SFC style src', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const compiled = '/* component-hub:compiled-css */\n.box { color: red; }'
    const scope = { 'src/Box.vue': '<template><div/></template><style lang="scss" src="./theme.scss" scoped />', 'src/theme.scss': compiled }
    const module = await resolve(runtime, 'src/Box.vue', notes, scope)
    expect(module.content).toContain('<style scoped >' + compiled + '</style>')
    expect(module.content).not.toContain('lang="scss"')
    await resolve(runtime, 'src/theme.scss', notes, scope)
    expect(document.querySelector('style[data-preview-style="src/theme.scss"]')?.textContent).toBe(compiled)
    expect(notes).toEqual([])
  })

  it('forces a compilable module type for json and unsupported sources', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    expect(await resolve(runtime, 'src/data/options.json', notes)).toEqual({ type: '.mjs', content: 'export default {"a":1};' })
    expect(() => runtime.previewResolveModule({ ...files, 'src/Legacy.tsx': 'export const Legacy = () => <div />' }, 'src/Legacy.tsx', notes))
      .toThrow('不支持编译关联文件类型：src/Legacy.tsx')
  })

  it('inlines repository type declarations and keeps the real module type', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const source = [
      "import type { ButtonProps } from './types'",
      "import type { Missing } from './missing'",
      "import type { Ref } from 'vue'",
      "const label = 'x'",
    ].join('\n')
    const scope = { ...files, 'src/components/Button/useButton.ts': source }
    const resolved = await resolve(runtime, 'src/components/Button/useButton.ts', notes, scope)
    expect(resolved.type).toBe('.ts')
    expect(resolved.content).toContain('interface ButtonProps { label: string }')
    expect(resolved.content).not.toContain('import type')
    expect(resolved.content).toContain("const label = 'x'")
    // 关联类型文件不在包里时用宽松类型占位，否则 defineProps<X>() 会直接编译失败
    expect(resolved.content).toContain('type Missing = { [key: string]: any };')
    expect(resolved.content).toContain('type Ref = { [key: string]: any };')
  })

  it('does not fail the whole preview when a style file is absent', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const scope = { 'src/components/Solo/index.vue': '<template><div /></template>' }

    expect(await resolve(runtime, 'src/components/Solo/index.scss', notes, scope)).toEqual({ type: '.mjs', content: '' })
    expect(() => runtime.previewResolveModule(scope, 'src/components/Solo/helper', [])).toThrow(/没有关联文件/)
  })

  it('serves server-side bundled vendor modules and keeps keys in sync with the backend', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const bundled = {
      ...files,
      '__preview_vendor__/lodash-es.mjs': 'export const debounce = (value) => value; export default debounce',
      '__preview_vendor__/~acompany~sui.mjs': 'export const Button = {}',
    }
    // 与后端 PreviewVendorBundler.vendorKey 完全一致的命名
    expect(runtime.previewVendorKey('lodash-es')).toBe('__preview_vendor__/lodash-es.mjs')
    expect(runtime.previewVendorKey('@company/ui')).toBe('__preview_vendor__/~acompany~sui.mjs')
    expect(runtime.previewVendorKey('lodash-es/debounce')).toBe('__preview_vendor__/lodash-es~sdebounce.mjs')
    expect(runtime.previewVendorKey('weird~name')).toBe('__preview_vendor__/weird~~name.mjs')

    const served = await resolve(runtime, 'lodash-es', notes, bundled)
    expect(served).toEqual({ type: '.preview-vendor', content: '__preview_vendor__/lodash-es.mjs' })
    const artifact = await resolve(runtime, '__preview_vendor__/lodash-es.mjs', notes, bundled)
    expect(artifact.type).toBe('.mjs')
    expect(artifact.content).toContain('export const debounce')
    // 只打包了整包时，子路径也退回到整包产物
    const subpath = await resolve(runtime, 'lodash-es/debounce', notes, bundled)
    expect(subpath).toEqual({ type: '.preview-vendor', content: '__preview_vendor__/lodash-es.mjs' })
    expect(await resolve(runtime, '@company/ui', notes, bundled)).toEqual({ type: '.preview-vendor', content: '__preview_vendor__/~acompany~sui.mjs' })
    // 打包成功后不再产生降级提示
    expect(notes).toEqual([])
  })

  it('keeps the vue and ts types, and hands esm over as a module type', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    expect((await resolve(runtime, 'src/components/Button/index.vue', notes)).type).toBe('.vue')
    expect((await resolve(runtime, 'src/hooks/useClick', notes)).type).toBe('.ts')
    expect((await resolve(runtime, 'src/hooks/useClick.ts', notes)).type).toBe('.ts')
    // 沙箱把 .js 当脚本解析，ESM 源码必须按 .mjs 交给编译器
    const legacy = await resolve(runtime, 'src/utils/legacy.js', notes, { ...files, 'src/utils/legacy.js': 'export default 1' })
    expect(legacy.type).toBe('.mjs')
  })

  it('rejects missing runtime packages instead of returning an invalid default-only proxy', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    expect(() => runtime.previewResolveModule(files, 'lodash-es', notes)).toThrow('无法加载运行依赖：lodash-es')
    expect(notes).toHaveLength(1)
    expect(notes[0]).toContain('lodash-es')
    expect(() => runtime.previewResolveModule(files, 'element-plus', notes)).toThrow('预置运行时模块未加载')
    expect(await resolve(runtime, 'element-plus/dist/index.css', notes)).toEqual({ type: '.mjs', content: '' })
    expect(notes).toHaveLength(1)
  })

  it('reports local files that are truly absent from the package', () => {
    const runtime = loadRuntime()
    expect(() => runtime.previewResolveModule(files, 'src/hooks/useMissing', [])).toThrow(/没有关联文件/)
    expect(() => runtime.previewResolveModule(files, '../../hooks/useMissing', [])).toThrow(/没有关联文件/)
    // @/ 是默认别名，解析不到属于仓库内文件缺失，不能当成外部包静默降级
    expect(() => runtime.previewResolveModule(files, '@/hooks/useMissing', [])).toThrow(/没有关联文件/)
  })

  it('finds the repository file behind a relative import resolved from the sandbox root', async () => {
    const runtime = loadRuntime()
    // 示例被注入成 example-1.vue，loader 会把 ./HubButton.vue 解析成不带目录的裸文件名
    const scope = {
      'src/components/HubButton.vue': '<template><button class="hub">{{ label }}</button></template>',
      'example-1.vue': '<template><HubButton label="提交申请" /></template>',
    }
    expect(runtime.previewFindKey(scope, 'HubButton.vue')).toBe('src/components/HubButton.vue')
    const notes: string[] = []
    const resolved = await resolve(runtime, 'HubButton.vue', notes, scope)
    expect(resolved.type).toBe('.vue')
    expect(resolved.content).toContain('hub')
    expect(notes).toEqual([])
  })

  it('does not guess a bare file name when the package holds several matches', () => {
    const runtime = loadRuntime()
    const ambiguous = { 'src/a/Card.vue': 'a', 'src/b/Card.vue': 'b' }
    expect(runtime.previewFindKey(ambiguous, 'Card.vue')).toBeNull()
  })

  it('reports a bare source file missing from the package as a missing related file', () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const scope = { 'index.vue': '<template><div /></template>' }
    expect(() => runtime.previewResolveModule(scope, 'HubButton.vue', notes)).toThrow('没有唯一匹配的关联文件：HubButton.vue')
  })

  it('strips TypeScript assertions inside template expressions', async () => {
    const runtime = loadRuntime()
    const notes: string[] = []
    const scope = {
      'src/components/UserTable/index.vue': [
        '<script setup lang="ts">',
        'const emit = defineEmits<{ edit: [row: UserRecord] }>()',
        '</script>',
        '<template>',
        '  <p>Used as table</p>',
        "  <button @click=\"emit('edit', row as UserRecord)\">查看</button>",
        '  <span :title="(row as UserRecord).name">{{ row as UserRecord }}</span>',
        '</template>',
      ].join('\n'),
    }
    const resolved = await resolve(runtime, 'src/components/UserTable/index.vue', notes, scope)
    // 模板表达式里的断言必须去掉，否则模板编译器会报 Unexpected token
    expect(resolved.content).not.toContain('row as UserRecord')
    expect(resolved.content).toContain("emit('edit', row)")
    expect(resolved.content).toContain(':title="(row).name"')
    // 模板文本与脚本里的 TS 泛型不能被误伤
    expect(resolved.content).toContain('Used as table')
    expect(resolved.content).toContain('defineEmits<{ edit: [row: UserRecord] }>()')
    expect(notes).toEqual([])
  })

  it('resolves relative subpath and component-alias imports from example root to entry file', async () => {
    const runtime = loadRuntime()
    const hubScope = {
      'src/components/HubButton/index.vue': '<template><button class="hub"><slot /></button></template>',
      'example-2.vue': "<script setup lang=\"ts\">\nimport HubButton from './components/HubButton/index.vue'\n</script><template><HubButton /></template>",
    }
    expect(runtime.previewFindKey(hubScope, 'components/HubButton/index.vue')).toBe('src/components/HubButton/index.vue')
    expect(runtime.previewFindKey(hubScope, 'components/HubButton')).toBe('src/components/HubButton/index.vue')
    expect(runtime.previewFindKey(hubScope, 'HubButton.vue', {
      componentEntry: 'src/components/HubButton/index.vue',
      componentCode: 'HubButton',
    })).toBe('src/components/HubButton/index.vue')

    const notes: string[] = []
    const resolved = await runtime.previewResolveModule(hubScope, 'components/HubButton/index.vue', notes, {
      componentEntry: 'src/components/HubButton/index.vue',
      componentCode: 'HubButton',
    })
    expect(resolved.type).toBe('.vue')
    expect(await resolved.getContentData()).toContain('hub')
    expect(notes).toEqual([])
  })

  it('resolves relative paths from the importing file', () => {
    const runtime = loadRuntime()
    expect(runtime.previewResolveRelative('src/components/Button/index.vue', '../../hooks/useClick')).toBe('src/hooks/useClick')
    expect(runtime.previewResolveRelative('src/a/b/c.ts', './d')).toBe('src/a/b/d')
  })
})
