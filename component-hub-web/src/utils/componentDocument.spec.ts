// @vitest-environment jsdom
import { describe, expect, it } from 'vitest'
import { reactive } from 'vue'
import { replaceDocumentSections, type DocumentSections } from './componentDocument'

/** 编辑与 AI 导入共用的区块复制契约，重点保留数组引用和缺失区块兼容。 */
describe('component document sections', () => {
  function document(): DocumentSections {
    return reactive({ props: [], events: [], slots: [], methods: [], cssVariables: [], dependencies: [], examples: [] })
  }
  it('replaces content while keeping every existing reactive array', () => {
    const target = document()
    const previous = { ...target }
    const source = { examples: [{ title: '上传', framework: 'Vue', description: '', sourceCode: '<template/>', sortNo: 1 }] }
    replaceDocumentSections(target, source)
    for (const key of Object.keys(previous) as Array<keyof DocumentSections>) expect(target[key]).toBe(previous[key])
    expect(target.examples).toEqual(source.examples)
    target.examples.push({ title: '第二个示例', framework: 'Vue', description: '', sourceCode: '', sortNo: 2 })
    expect(source.examples).toHaveLength(1)
  })
  it('clears missing optional sections when replacing an older AI draft', () => {
    const target = document()
    target.slots.push({ name: 'default', description: '', slotProps: '', fallbackContent: '', versionNo: '', sortNo: 1 })
    replaceDocumentSections(target, {})
    expect(target.slots).toEqual([])
  })
})
