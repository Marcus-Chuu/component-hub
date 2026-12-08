// @vitest-environment node
import { build } from 'esbuild'
import { fileURLToPath } from 'node:url'
import { describe, expect, it } from 'vitest'

describe('previewModuleResolver production bundle', () => {
  it('keeps the serialized resolver executable after minification', async () => {
    const bundled = await build({
      stdin: {
        contents: `
          import { previewResolverPrelude } from './previewModuleResolver.ts'
          export const result = new Function(previewResolverPrelude + \`
            return previewFindKey({ 'src/Minified.vue': '<template />' }, 'src/Minified')
          \`)()
        `,
        resolveDir: fileURLToPath(new URL('.', import.meta.url)),
        sourcefile: 'preview-minification-regression.ts',
        loader: 'ts',
      },
      bundle: true,
      minify: true,
      platform: 'node',
      format: 'cjs',
      target: 'node20',
      write: false,
    })
    const module = { exports: {} as { result?: string } }
    new Function('module', 'exports', bundled.outputFiles[0].text)(module, module.exports)

    expect(module.exports.result).toBe('src/Minified.vue')
  })
})
