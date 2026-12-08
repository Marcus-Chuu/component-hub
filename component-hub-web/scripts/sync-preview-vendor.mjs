import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises'
import { fileURLToPath } from 'node:url'
import { join } from 'node:path'

const root = fileURLToPath(new URL('..', import.meta.url))
const output = join(root, 'public/preview-vendor')
const files = {
  'vue/dist/vue.global.prod.js': 'vue.global.prod.js',
  'vue2/dist/vue.min.js': 'vue2.min.js',
  'vue3-sfc-loader/dist/vue3-sfc-loader.js': 'vue3-sfc-loader.js',
  'vue3-sfc-loader/dist/vue2-sfc-loader.js': 'vue2-sfc-loader.js',
  'element-plus/dist/index.full.min.js': 'element-plus.min.js',
  'element-plus/dist/index.css': 'element-plus.css',
  'element-ui/lib/index.js': 'element-ui.js',
  'element-ui/lib/theme-chalk/index.css': 'element-ui.css',
  'element-ui/lib/theme-chalk/fonts/element-icons.woff': 'fonts/element-icons.woff',
  'element-ui/lib/theme-chalk/fonts/element-icons.ttf': 'fonts/element-icons.ttf',
}
await mkdir(join(output, 'fonts'), { recursive: true })
await Promise.all(Object.entries(files).map(([source, target]) => copyFile(join(root, 'node_modules', source), join(output, target))))
// The sandbox has an opaque origin. Remote font URLs would require CORS headers even
// on the same host; embed the two small Element UI fonts and retain font-src data:.
const fonts = Object.fromEntries(await Promise.all(['woff', 'ttf'].map(async extension => [
  extension, (await readFile(join(output, `fonts/element-icons.${extension}`))).toString('base64'),
])))
const cssPath = join(output, 'element-ui.css')
const css = await readFile(cssPath, 'utf8')
await writeFile(cssPath, css.replace(/url\(["']?fonts\/element-icons\.(woff|ttf)["']?\)/g,
  (_, extension) => `url(data:font/${extension};base64,${fonts[extension]})`))
