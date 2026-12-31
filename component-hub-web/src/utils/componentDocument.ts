import type { ComponentDraft } from '../api/admin'

/** 人工编辑与 AI 草稿共享的文档区块，新增区块时在此统一登记。 */
const sectionNames = ['props', 'events', 'slots', 'methods', 'cssVariables', 'dependencies', 'examples'] as const
export type DocumentSections = Pick<ComponentDraft, typeof sectionNames[number]>

/**
 * 逐区块复制条目，保留表单现有数组引用及 Vue 的响应式订阅。
 * 缺失区块按空列表处理，并避免表单直接复用来源数组而意外修改草稿缓存。
 */
export function replaceDocumentSections(target: DocumentSections, source: Partial<DocumentSections>) {
  for (const name of sectionNames) {
    const items: unknown[] = target[name]
    items.splice(0, items.length, ...(source[name] ?? []))
  }
}
