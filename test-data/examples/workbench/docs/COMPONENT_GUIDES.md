# 组件说明测试样例

以下 Markdown 可以直接复制到组件中心的三个说明字段中，与 AI 输出进行对照。此文件只是文档，不自动向数据库插入示例组件。

## HubButton

### 使用说明

1. 引入 `HubButton`，通过 `label` 设置操作文字。
2. 根据操作重要性设置 `variant`：`primary`、`secondary` 或 `danger`。
3. 提交期间设置 `loading`；权限不足或不可操作时设置 `disabled`。

```vue
<HubButton label="提交申请" variant="primary" @click="submit" />
```

### 无障碍说明

1. 使用原生 `button`，支持 Tab 聚焦及 Enter / Space 激活。
2. 焦点有可见轮廓，不能仅用颜色表达按钮含义。
3. 加载时输出 `aria-busy` 并禁用按钮；替换插槽时保留可读的操作名称。

### 兼容性说明

1. 使用 Vue 3 与 TypeScript，**不支持 Vue 2 / IE**。
2. 浏览器目标为现代 Chrome、Edge、Firefox、Safari；尚未执行跨浏览器认证。
3. 单文件上传即可测试，不依赖 Element Plus、企业 npm 包或业务 API。

## MetricCard

### 使用说明

1. 设置 `title`、`value`、`change`、`description`，`change` 为带符号的百分比。
2. 使用 `badge` 命名插槽替换右上角标签。
3. 监听 `detail(title)` 跳转业务明细；此组件自身不会发起请求。

### 无障碍说明

1. 标题使用语义化 `h3`，操作使用原生按钮。
2. 增长和下降同时显示箭头、数值及文字，不仅依赖红绿颜色。
3. 确保外层页面标题层级合理，窄屏允许卡片纵向排列。

### 兼容性说明

1. 需要 Vue 3；格式化使用浏览器 `Intl.NumberFormat`。
2. 关联文件包含 `types.ts`、`labels.json`、`metric-card.css` 和两个别名导入。
3. 用仓库解析验证完整效果；单文件模式不含这些关联依赖。

## FilterBar / UserTable / UserForm

### 使用说明

1. `FilterBar` 用 `v-model` 同步 `{ keyword, status }`，监听 `search` 获取查询参数。
2. `UserTable` 接收 `rows` 与 `pageSize`；用 `actions` 插槽读取 `{ user }`，或监听 `edit`。
3. `UserForm` 接收 `initialValue`；有效表单触发 `submit(user)`，异步保存期间传入 `submitting`。

| 组件 | 暴露方法 | 事件 |
| --- | --- | --- |
| FilterBar | 无 | `search` / `reset` / `update:modelValue` |
| UserTable | `clearSelection()` | `edit` / `selection-change` |
| UserForm | `validate(): Promise<boolean>` / `reset()` | `submit` / `cancel` |

### 无障碍说明

1. 查询区域有名称，输入框有标签，回车提交不会刷新页面。
2. 表格保留列标题，空数据提供文本说明；加载时提供 `role="status"`。
3. 表单使用 Element Plus 标签和校验信息，键盘可以完成填写和提交。

### 兼容性说明

1. Vue 3 + Element Plus 2，仓库解析需要携带类型文件、格式化工具与子组件。
2. 表格宽度不足时允许横向滚动，不将完整桌面表格强行挤进窄屏。
3. 示例 API 延迟 180ms，仅内存持久化；不是生产用户服务。

## DashboardPanel / AuditSummary

### 使用说明

1. `DashboardPanel` 组合指标、查询及成员列表；首次打开已有虚构数据。
2. 监听 `view-user` / `view-metric` 打开详情，使用 `toolbar` 替换工具区。
3. `AuditSummary` 是独立的企业依赖验收用例，不影响其他组件的基础预览。

### 无障碍说明

1. 面板标题使用 `h2`，内部指标标题使用 `h3`。
2. 查询和分页保留可操作按钮，错误通过文字展示。
3. 审核进度同时提供数量和百分比，不只显示进度条。

### 兼容性说明

1. DashboardPanel 本地依赖全部来自仓库，仅 Vue / Element Plus 需要预览运行时支持。
2. AuditSummary 依赖 `@workbench/utils`；默认安全配置不运行仓库命令，未打包时应准确提示降级。
3. 完整项目构建与组件沙箱是不同环境，应同时验证，不能只凭构建成功判定动态预览通过。

## 旧数据编号排版回归

将 `1. 安装组件 2. 引入组件 3. 绑定事件` 或 `1、键盘操作；2、焦点管理；3、读屏支持` 粘贴到说明字段，三个要点应分别展示成独立列表行。代码块、`Vue 3.5` 等版本号不应被拆开。
