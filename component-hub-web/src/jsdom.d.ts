/**
 * jsdom 不随包提供类型声明，这里只声明预览运行时集成测试用到的部分。
 */
declare module 'jsdom' {
  export interface JsdomOptions {
    /** 允许运行页面内脚本 */
    runScripts?: 'dangerously' | 'outside-only'
    /** 加载外部资源（预览沙箱依赖它加载 preview-vendor） */
    resources?: 'usable' | unknown
    /** 提供 requestAnimationFrame 等可视化 API */
    pretendToBeVisual?: boolean
    /** 文档 URL */
    url?: string
    /** Register message/error listeners before fast classic scripts execute. */
    beforeParse?: (window: Window & typeof globalThis) => void
  }

  export class JSDOM {
    static fromURL(url: string, options?: JsdomOptions): Promise<JSDOM>
    constructor(html?: string, options?: JsdomOptions)
    readonly window: Window & typeof globalThis
  }
}
