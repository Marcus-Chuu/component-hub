# Workbench：Component Hub 真实前端测试仓库

可独立运行的 Vue 3 + TypeScript + Element Plus + Vue Router + Vite 项目，不是只有几个源码片段的空仓库。包含运营总览、成员管理、组件示例三个页面及八个组件。全部人员、指标、邮箱均为虚构数据；仿异步 API 仅修改浏览器内存，不连接真实后端、不向组件中心自动灌入数据。

## 运行

需要 Node.js 22.12+（建议使用最新 Node 22/24 LTS）。

```powershell
cd D:\Codex\ComponentHub\test-data\repositories\workbench
npm ci
npm run dev
```

打开 http://localhost:5180。默认只监听本机；如需局域网访问，显式运行 `npm run dev -- --host 0.0.0.0`。5180 被占用时会直接报错，不悄悄切换端口。

```powershell
npm test
npm run build
npm run preview
```

锁文件已纳入 Git。`@workbench/utils` 是仓库内的 `file:` 工具包，用于模拟企业私有依赖，没有私有 npm 源或安装脚本。Vue、Vite 等第三方包首次安装仍需可用 npm 源。

## 仓库管理配置

- Git 地址：`file:///D:/Codex/ComponentHub/test-data/repositories/workbench`
- 默认分支：`main`
- 路径别名：`@=src,@theme=src/theme`（tsconfig / Vite 也已声明，自动解析即可）
- 所属系统：现有“基础组件库”。仓库中的 DashboardPanel / UserTable / UserForm 可选择“业务组件”类型。

本地开发已允许 file 仓库；服务器部署时必须使用服务器能访问到的 Git 地址，不能直接填写开发机 D 盘路径。不要为了示例仓库开启生产环境的本地文件仓库权限。

## 点击上传测试，不需要手填组件路径

打开组件中心后台 → AI 解析 → 仓库解析，选择所属系统和 main 分支，点击上传下表中的 `index.vue`。后端按照“文件名 + 源码内容”定位组件；八个同名 index.vue 内容不同，可以验证不会误选入口。上传前请保存源码并提交 Git，未提交的修改不能被仓库解析定位。

| 组件 | 要上传的文件 | 主要验收点 |
| --- | --- | --- |
| HubButton | `src/components/HubButton/index.vue` | 自包含源码，单文件及仓库模式、Props、默认插槽、click、disabled、loading |
| StatusTag | `src/components/StatusTag/index.vue` | Element Plus 导入、枚举值、computed、类型文件 |
| MetricCard | `src/components/MetricCard/index.vue` | tsconfig/Vite 别名、跨目录工具、外置类型、JSON、CSS、命名插槽、detail |
| FilterBar | `src/components/FilterBar/index.vue` | v-model、表单、search/reset/update:modelValue、actions 插槽 |
| UserTable | `src/components/UserTable/index.vue` | 引用 StatusTag、分页、空态、selection-change、actions 作用域插槽、clearSelection 方法 |
| UserForm | `src/components/UserForm/index.vue` | 校验、submit/cancel、help 插槽、validate/reset 方法、加载禁用 |
| DashboardPanel | `src/components/DashboardPanel/index.vue` | 跨组件依赖、composable → API → mocks、异步过滤、首次可见数据、事件转发 |
| AuditSummary | `src/components/AuditSummary/index.vue` | 可选高级用例：企业 file: 依赖的打包或准确降级提示 |

建议先用 **HubButton** 验证单文件模式，再用 **MetricCard** / **DashboardPanel** 验证仓库依赖收集。单文件模式不会携带相邻类型、JSON、CSS 或子组件，所以不应拿复杂组件的单文件上传结果作为完整预览基准。

## 手工端到端验收

1. 仓库管理中检测连接，应成功读取 main。
2. 点击上传 HubButton，等待解析，检查属性、事件及说明，然后保存草稿。
3. 草稿预览改变 label、variant、loading、disabled，点击按钮检查 click 日志；禁用时不能点击。
4. 上传 MetricCard，确认数值、负增长、样式和 badge 插槽可见，点击“查看明细”产生 detail。
5. 上传 DashboardPanel，首次就显示三张指标卡和成员列表，搜索“前端”或筛选“待审核”；不应该出现缺失本地关联文件提示。
6. 上传 UserTable，设置 rows 为 `[]` 验证空态；测试分页及 actions 作用域插槽。
7. 上传 UserForm，先空表单保存验证错误，再填写有效邮箱保存，检查 submit 结构化参数。
8. 发布组件，在公开文档页验证预览与使用说明、无障碍说明、兼容性说明的 Markdown 排版。

模型不可用时会走 RULE_FALLBACK，规则文档需要人工检查，组件编码也可能需要改成组件目录名。测试数据没有预先写入组件中心，需要实际走“解析 → 保存 → 预览 → 发布”。

### AuditSummary 的安全边界

默认禁止执行仓库安装/构建命令。AuditSummary 在未配置服务端打包时应显示私有依赖的降级提示，不应被当作基础用例失败。若要测试成功打包，需要在**独立低权限、隔离的可信构建环境**中安装该仓库依赖并配置受控 esbuild；不要仅为此用例在生产应用进程里开启 `trusted-build-environment`。其他七个组件不依赖此开关。

## 项目结构

```text
src/
  api/              仿异步接口、过滤与重复邮箱错误
  components/       八个可复用组件及交互测试
  composables/      异步列表状态，避免过期请求覆盖新结果
  mocks/            虚构成员数据
  router/           三个实际路由
  styles/           应用布局
  theme/            路径别名主题令牌
  types/            跨组件类型
  utils/            格式化函数
  views/            总览、成员管理、示例页面
packages/workbench-utils/  企业工具包模拟
docs/COMPONENT_GUIDES.md   Markdown 文档及测试清单
```

服务端验收（从 component-hub-server 目录执行）：

```powershell
mvn -o -Dtest=WorkbenchRepositoryAcceptanceTest test
```

源码收集和上传定位用例无需模型或数据库。真实克隆/企业依赖打包用例需要本示例的 Git main 提交、`npm ci`，以及主前端已有 esbuild。旧 `sample-repository-nimbus` 仍作为独立自动化回归夹具保留，不是本次手工验收的默认仓库。
