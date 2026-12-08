import MarkdownIt from 'markdown-it'

// 文档来自用户录入和 AI 输出，不允许其中的 HTML 成为可执行页面内容。
const markdown = new MarkdownIt({ html: false, breaks: true, linkify: false })

/** 兼容旧说明中挤在一行的连续编号，以及「1、」「1）」形式的要点。 */
export function normalizeDocumentationMarkdown(source: string): string {
  let fence: { marker: string; length: number } | undefined
  return source.replace(/\r\n?/g, '\n').split('\n').map((line) => {
    const delimiter = line.match(/^ {0,3}(`{3,}|~{3,})(.*)$/)
    if (fence) {
      if (delimiter && delimiter[1]![0] === fence.marker && delimiter[1]!.length >= fence.length && !delimiter[2]!.trim()) fence = undefined
      return line
    }
    if (delimiter) {
      fence = { marker: delimiter[1]![0]!, length: delimiter[1]!.length }
      return line
    }
    if (/^( {4}|\t)/.test(line)) return line

    // 行内代码和链接里的数字不是列表标记。
    const protectedSpans = [...line.matchAll(/(`+).*?\1|!?\[[^\]]*\]\([^)]*\)/g)]
      .map((match) => ({ start: match.index!, end: match.index! + match[0].length }))
    const markers = [...line.matchAll(/(^|[ \t:：;；])([1-9]\d{0,2})([.)）、])(?=[ \t]|\p{Script=Han})[ \t]*/gu)]
      .filter((match) => !protectedSpans.some((span) => match.index! >= span.start && match.index! < span.end))
    if (!markers.length) return line
    if (markers.length === 1) {
      // 标准 Markdown 列表保留原样；只规范行首的中文编号。
      return line.replace(/^( {0,3})(\d+)[、）][ \t]*/, '$1$2. ')
    }
    // 只拆连续的 1、2、3，避免把正文中的零散数字、版本号当成要点。
    if (!markers.every((match, index) => Number(match[2]) === index + 1)) return line
    const first = markers[0]!
    const prefix = line.slice(0, first.index! + first[1]!.length).trimEnd()
    const items = markers.map((match, index) => {
      const start = match.index! + match[0].length
      const end = markers[index + 1]?.index ?? line.length
      return `${match[2]}. ${line.slice(start, end).trim()}`
    })
    return (prefix ? `${prefix}\n\n` : '') + items.join('\n')
  }).join('\n')
}

export function renderDocumentationMarkdown(source: string): string {
  return markdown.render(normalizeDocumentationMarkdown(source))
}
