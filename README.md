# Component Hub（组件中心）

Component Hub 是企业内部前端组件发现、阅读、录入和维护平台。当前工程采用单 Maven 模块，通过 Java package 划分认证、组件、分类、仓库、AI 和文件业务边界；部署时只需要一个 Spring Boot JAR 和一个 Vue 静态目录。

## 技术栈

- 后端：JDK 21、Spring Boot 3.5、Spring Security、MyBatis-Flex、Oracle、JGit、Apache Tika
- AI：Spring AI OpenAI Starter、DeepSeek OpenAI 兼容接口，默认 DeepSeek V4.1 Flash（`deepseek-flash`），可选 V4 Pro（`deepseek-v4-pro`）
- 前端：Vue 3、TypeScript、Pinia、Vue Router、Element Plus、Tabler Icons、Vite
- 视觉基线：`prototype/artifacts/final/`

## 工程目录

```text
ComponentHub/
├─ component-hub-server/               单模块 Spring Boot 后端
│  ├─ db/oracle/                        Oracle 建表与增量升级脚本
│  ├─ sample-repository/                本地 JGit / AI 验收仓库
│  └─ src/main/java/com/company/componenthub/
│     ├─ auth/                           JWT 登录与数据权限
│     ├─ component/                      公开组件文档与后台组件维护
│     ├─ category/                       分类管理
│     ├─ repository/                     系统 Git 仓库配置
│     ├─ ai/                             DeepSeek、规则兜底、任务与 SSE
│     └─ file/                           图片和 AI 来源文件
├─ component-hub-web/                   Vue 3 正式前端
├─ data/uploads/                         本地上传目录
├─ data/repositories/                    JGit 缓存目录
└─ prototype/artifacts/final/            最终高保真原型截图
```

## 本地 Oracle

开发环境连接已经直接写在 `component-hub-server/src/main/resources/application.yml`：

```text
URL：jdbc:oracle:thin:@//localhost:1521/FREEPDB1.localdomain
Schema：COMPONENT_HUB
```

完整的 Oracle 版本、管理员账号、业务账号、CDB/PDB 说明记录在：

```text
D:\Oracle\product\26ai\Oracle-Local-Installation.md
```

数据库脚本按顺序执行：

```sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/01-schema.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/02-seed-data.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/03-mvp-upgrade.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/04-component-api-extension.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/05-component-draft-nullable-relations.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/06-component-live-preview.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/07-auto-draft-log.sql
```

`03-mvp-upgrade.sql` 是 MVP 增量脚本：保留原有 13 张表和演示数据，新增文件、图片、标签、AI 来源、浏览日统计和审计表，并初始化三类角色账号。

`04-component-api-extension.sql` 扩展组件文档模型，新增 Slots、Methods、CSS Variables、Dependencies 四类结构化参数，并增加无障碍说明与兼容性说明。已有数据库只执行一次该增量脚本；新环境按上面的顺序执行全部脚本。

`05-component-draft-nullable-relations.sql` 放宽草稿阶段的分类和系统关联；`06-component-live-preview.sql` 增加 AI 源码包持久化和 Vue 3 动态预览。组件文档页可调整 Props、Slots，并查看 Events 实时日志。

`07-auto-draft-log.sql` 增加自动草稿定时任务的执行日志表，用于按仓库提交号增量跳过已处理仓库。

已经部署过旧版本的库，执行一次 `component-hub-server/db/oracle/ddl/upgrade-auto-draft-setting.sql`：给执行日志补 `SKIPPED_COUNT`（被判定为非组件文件而跳过的数量），并创建单行配置表 `AUTO_DRAFT_SETTING`（定时扫描开关）。

## 自动草稿定时任务

**开关在管理端页面「系统配置 → 自动扫描」上，运行时可切换，改完即时生效**；配置项只作为配置行不存在时的初始值：

```yaml
component-hub:
  ai:
    auto-draft:
      enabled: false        # 仅作为 AUTO_DRAFT_SETTING 初始值，之后以数据库为准
      cron: "0 0 3 * * *"   # 调度周期，改这里需要重启后端
      overwrite: SKIP       # SKIP=同名组件跳过；OVERWRITE=覆盖
      max-components: 20    # 每个仓库单轮最多处理的组件入口数
      max-scan-results: 200 # 每个仓库单轮最多收集的候选文件数（上限 500）
      system-user-id: 0     # 落库与审计使用的系统用户
```

组件入口的识别分两步，**先规则扫描、再模型复核**：

1. **规则扫描（确定性）**：遍历仓库挑出候选文件，只处理 `.vue`；`node_modules`、`dist`、`build`、`.git`、`public`、`assets` 等目录直接剪枝；跳过 `examples`、`demo`、`docs`、`test`、`__tests__`、`playground` 等目录，以及 `*.spec.vue`、`*.test.vue`、`*.stories.vue` 这类文件；跳过仓库根目录与 `src` 直属的应用入口（`App.vue`、`main.vue`、`index.vue`）；必须有 `<template>`，且要么位于 `components`/`widgets`/`blocks`/`ui` 目录，要么具备 `defineProps`、`defineEmits`、`<slot>` 等组件接口。
2. **模型复核（可选增强）**：把候选清单作为纯文本交给模型，判断每个候选是否为可复用组件并给出 PascalCase 英文名；**不需要工具调用**，模型不可用或返回不合法时自动沿用规则结果。位于组件目录下的候选即使被模型否定也保留（目录约定比模型判断更可靠），组件目录之外被判定为非组件的候选会被剔除并计入日志的"跳过非组件"。

草稿的**分类与版本号**自动填充规则：

- **分类**：把数据库里启用状态的分类清单作为闭集写进提示词，模型只能从中返回 `categoryName`，落库前再按仓库所属部门与组件类型解析成 `category_id`；AI 解析（手动导入）的草稿同样带这个字段，编辑页会按同名分类自动选中。模型没给或匹配不到时留空，由维护者选择。
- **版本号**：新建组件沿用模型给出的版本（缺省 `v0.1.0`）；`overwrite=OVERWRITE` 覆盖已有组件时，取库里该编码的现有版本并给最后一段数字 +1（`v1.0.0` → `v1.0.1`）。注意组件在库里是**一行**，发布不会新建行，所以 `SKIP` 策略下不会产生新版本。
- **组件编码以仓库目录名为准**：模型偶尔会把某个入口命名成另一个组件的编码，在 `OVERWRITE` 策略下会把内容写进别的组件；扫描会把编码纠正回入口目录名（`src/components/UserTable/index.vue` → `UserTable`）并在后端日志留一行告警。AI 解析（手动导入）不受此约束，仍由模型命名。

已存在同名组件按 `overwrite` 策略处理，同一提交号处理成功后会增量跳过。自动扫描的开关、周期、覆盖策略与上限都写在 `application.yml` 的 `component-hub.ai.auto-draft` 下（开关的运行时状态在数据库，页面上切换）。

手动触发与定时任务的差异：

- **「立即扫描一次」（手动触发）忽略提交号强制重扫**，人点了按钮就一定会有结果，日志里必然新增一行；同名组件已存在（`SKIP` 策略）时不会再调用模型生成注定被丢弃的草稿；
- **定时任务按提交号增量**，仓库自上次成功扫描后没有新提交则整体跳过（只在后端日志留一行记录）；
- 自动扫描产出的是 **草稿**，需要在分类管理里打开组件并发布后才会出现在组件文档页。

## 删除组件

组件录入/编辑页底部（仅已保存过的组件）提供 **删除组件**：二次确认后执行逻辑删除（`DELETED=1`），前台文档、后台列表与"待发布草稿"都不再展示，子表（属性、事件、示例、预览包等）保留可追溯；维护者只能删除本部门的组件。

已经部署过旧版本的库，执行一次 `component-hub-server/db/oracle/ddl/upgrade-component-code-reuse.sql`：把 `COMPONENT` 的 `UK_COMPONENT_CODE` 从普通唯一约束（含已删除行）改为**只约束未删除行的函数索引**。否则删掉组件后编码仍被占用，重新解析同名组件会报"组件英文名已经存在"（自动扫描会跳过并记一条说明，不会整仓失败）。执行后删除的编码即可被重新解析生成。

已知限制：`COMPONENT` 表的 `UK_COMPONENT_CODE` 唯一约束**包含逻辑删除的行**，因此一个组件被逻辑删除后它的编码仍被占用。此时扫描会跳过该入口并在日志"说明"列写明 `组件编码已被占用（同名组件被删除后仍占用编码，需要单独处理）`，**不会**把整个仓库标记为失败；如需让编码在删除后可复用，需要把该唯一约束改为只约束未删除行（Oracle 函数索引：`CREATE UNIQUE INDEX UK_COMPONENT_CODE ON COMPONENT (CASE WHEN DELETED = 0 THEN CODE END)`）。

执行中文脚本前建议在 PowerShell 设置：

```powershell
$env:NLS_LANG = "SIMPLIFIED CHINESE_CHINA.AL32UTF8"
```

## 本地测试账号

三个账号统一使用本地开发密码 `ComponentHub#Dev2026`：

| 工号 | 角色 | 权限 |
| --- | --- | --- |
| `FE0001` | `ADMIN` | 维护全部部门数据 |
| `FE1001` | `MAINTAINER` | 只维护前端平台部数据 |
| `FE2001` | `USER` | 只访问公开页面，后台返回 403 |

生产部署前必须删除、禁用或重置这些测试账号。

## DeepSeek 配置

本地配置使用：

```text
Base URL：https://api.deepseek.com
协议：OpenAI 兼容 Chat Completions
```

### 模型选项配置

模型列表配置在 `component-hub-server/src/main/resources/application.yml` 的 `component-hub.ai.models`：

```yaml
component-hub:
  ai:
    models:
      - code: deepseek-flash
        name: DeepSeek V4.1 Flash
        enabled: true
      - code: deepseek-v4-pro
        name: DeepSeek V4 Pro
        enabled: true
```

- `enabled: false` 的模型不会出现在列表中；列表为空时回退到 `spring.ai.openai.chat.options.model`（默认 `deepseek-flash`）。
- AI 解析页的“解析模型”下拉由前端调用 `GET /admin/ai/tasks/config` 动态获取，选项来自上面的配置，不是写死的；提交任务时携带选中的 `modelName`，后端校验模型已配置后才发起调用。

V4.1 Flash 的 API ID 为 `deepseek-flash`，不是版本展示名；V4 Pro 为 `deepseek-v4-pro`。模型白名单固定写在 `application.yml` 的 `component-hub.ai.models` 下（两份 profile 都继承），不再通过环境变量覆盖，升级模型时直接改这个列表。

两个 V4 模型默认开启思考。当前 Spring AI 工具调用链未回传 `reasoning_content`，因此请求显式设置 `thinking.type=disabled`，保持现有组件解析与仓库工具调用兼容；这不改变所选模型 ID。其他企业兼容模型不附加该字段。

### API Key 与多 Key 配置

兼容旧配置 `spring.ai.openai.api-key`（单个），同时支持 `component-hub.ai.api-keys` 列表配置多个 Key。两份 profile 各自给出本环境的 Key：

```yaml
# application-local.yml / application-prod.yml
component-hub:
  ai:
    api-keys:
      - sk-xxxx          # 本环境的第一个 Key
      - sk-yyyy          # 可继续追加做故障切换
    key-cooldown: 10m
```

启动时会把 `api-keys` 列表与 `spring.ai.openai.api-key` 合并，过滤空值和占位符后去重，每个 Key 建立独立的 API 客户端。

### 模型与 Key 的切换机制

- **模型切换**：用户在解析页选择模型后，任务请求携带 `modelName`，网关据此调用对应模型；模型切换只改变请求中的 `model` 参数，与 Key 轮换相互独立。
- **API Key 轮换**：属于**自动容灾切换，不是按请求负载均衡**：
  1. 默认复用上一次调用成功的 Key（粘性优先）；
  2. 调用失败且属于 Key 类错误（401/402/429、quota、insufficient balance、rate limit、额度、余额、限流）时，该 Key 进入冷却（默认 `key-cooldown: 10m`），冷却期内不再使用；
  3. 自动切换到下一个可用 Key 重试；
  4. 所有 Key 都不可用时任务报错，前端进入 `RULE_FALLBACK` 规则兜底。

不要在日志、前端代码或接口响应中输出 Key。Key 未填写或模型调用失败时，任务会自动使用规则解析并返回 `RULE_FALLBACK`、警告和待人工检查项；模型最多调用两次，第二次只用于修复结构化 JSON。

配置按环境拆成三份，**全部是固定值，不再使用 `${ENV:default}` 环境变量占位符**：

| 文件 | 用途 | 内容 |
| --- | --- | --- |
| `application.yml` | 公共配置 | 端口、MyBatis、Jackson、模型白名单、预览打包、自动扫描等与环境无关的项；`spring.profiles.active: local` |
| `application-local.yml` | **外网本机**（开发/联调） | 本机 Oracle 账密、DeepSeek 官方地址与 Key、JWT 密钥、本机存储目录、允许 `file://` 本地仓库 |
| `application-prod.yml` | **内网部署** | 内网 Oracle 账密、内网模型网关地址与 Key、JWT 密钥、`/var/lib/component-hub` 存储目录、禁用本地仓库、日志路径 |

profile 文件**只放环境相关与敏感项**，公共项一律留在 `application.yml`，不要重复声明。切换环境用启动参数：

```bash
# 本机（默认，无需参数）
java -jar component-hub-server-0.1.0-SNAPSHOT.jar

# 内网
java -jar component-hub-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

内网部署前把 `application-prod.yml` 里的库地址、库密码、模型网关地址与 Key、JWT 密钥替换成实际值。三份文件里的敏感信息都不应提交到公共 Git 仓库。

## 启动后端

Oracle 服务启动后执行：

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn test
mvn package
java -jar .\target\component-hub-server-0.1.0-SNAPSHOT.jar
```

验证：

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

常用地址：

- API：`http://localhost:8080/api`
- Swagger：`http://localhost:8080/swagger-ui.html`
- OpenAPI：`http://localhost:8080/v3/api-docs`

如果 8080 已被占用，可临时使用：

```powershell
java -jar .\target\component-hub-server-0.1.0-SNAPSHOT.jar --server.port=18080
```

## 启动前端

确保后端位于 8080：

```powershell
cd D:\Codex\ComponentHub\component-hub-web
$env:npm_config_cache = "D:\Codex\ComponentHub\.npm-cache"
npm install
npm run type-check
npm run test
npm run dev
```

访问 `http://localhost:5173/`。Vite 会将 `/api` 代理到 `http://localhost:8080`。

正式页面：

- `/`：首页
- `/guide`：使用指南
- `/components/:code?`：公开组件文档
- `/admin/components/create`：组件录入
- `/admin/components/:id/edit`：组件编辑
- `/admin/components/:id/preview`：草稿预览
- `/admin/components/ai-import`：仓库优先的 AI 解析
- `/admin/categories`：分类管理
- `/admin/system-repositories`：系统仓库配置
- `/403`：无后台权限

## 本地 Git 与 AI 验收仓库

开发环境允许 `file://` 仓库。示例仓库位于：

```text
D:\Codex\ComponentHub\component-hub-server\sample-repository
```

可运行的 Vue 3 / TypeScript / Element Plus 工作台示例，包含运营总览、成员管理、组件示例及八个可上传组件。首次检出工程时可从交付源码模板创建本地 Git 仓库：

```powershell
powershell -ExecutionPolicy Bypass -File .\tools\Initialize-WorkbenchRepository.ps1
cd .\component-hub-server\sample-repository
npm ci
npm run dev
```

访问 `http://localhost:5180`。脚本不会覆盖已有非空目录。源码模板位于 `examples/workbench/`；完整测试清单见 `examples/workbench/README.md`。

优先上传的示例入口：

```text
src/components/HubButton/index.vue
src/components/MetricCard/index.vue
src/components/DashboardPanel/index.vue
```

仓库地址为 `file:///D:/Codex/ComponentHub/component-hub-server/sample-repository`，分支为 `main`。在 AI 仓库解析中点击上传对应源码，不需要手工录入路径。生产配置默认禁止 `file://`，必须使用企业 Git 服务地址。旧 Nimbus 仓库仅保留为自动化回归夹具。

开发测试业务数据的备份清理与恢复脚本位于 `component-hub-server/db/oracle/dml/reset-test-business-data.sql` 和 `restore-test-business-data.sql`：保留账号、部门、分类、系统和仓库配置，不重置序列；仅在明确需要重置的测试库中人工执行，不在应用启动时自动灌入或清空数据。

## API 约定

统一响应：

```json
{
  "code": "OK",
  "message": "success",
  "data": {},
  "traceId": "..."
}
```

状态码：参数错误 400、未登录 401、无权限 403、不存在 404、乐观锁冲突 409、未处理异常 500。

主要能力包括：

- JWT 登录、注册、用户信息
- 公开首页、系统、部门、分类、组件列表、详情和浏览统计
- 组件聚合保存、预览、发布、逻辑删除和乐观锁
- 分类新增、修改、启停、前台可见和分类下组件
- 仓库新增、修改、启停和 JGit 连通性检测
- 图片上传读取删除；AI 单文件上传
- AI 仓库任务、文件任务、状态、SSE、结果和取消

组件录入页的结构化文档包括：

- `Attributes`：属性名、类型、默认值、可选值、必填和版本
- `Events`：事件名、回调参数、触发时机、返回值和版本
- `Slots`：插槽名、作用域参数、回退内容和版本
- `Methods`：方法参数、返回类型、异步标识和版本
- `CSS Variables`：可覆盖的主题变量、默认值、作用域和版本
- `Dependencies`：包名或资源、版本范围、依赖类型、是否必需和用途
- 文档说明：使用说明、无障碍说明、兼容性说明、示例代码和截图

## 构建与部署

后端产物：

```text
component-hub-server/target/component-hub-server-0.1.0-SNAPSHOT.jar
```

前端产物：

```powershell
cd D:\Codex\ComponentHub\component-hub-web
npm run build
```

```text
component-hub-web/dist/
```

Nginx 需要支持 Vue History 路由和 AI SSE：

```nginx
location / {
    try_files $uri $uri/ /index.html;
}

location /api/ {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_buffering off;
    proxy_read_timeout 300s;
    proxy_set_header Host $host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
}
```

## 验收命令

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn test
mvn package

cd D:\Codex\ComponentHub\component-hub-web
npm run type-check
npm run test
npm run build
```

视觉验收报告位于 `component-hub-web/design-qa.md`。报告只有在相同视口完成原型与浏览器实际页面对比，且 P0/P1/P2 清零后，才允许写入 `final result: passed`。

## 常见问题

- `ORA-12514`：本机 JDBC 服务名必须使用 `FREEPDB1.localdomain`。
- `batchDataSourceInitializer / Failed to determine DatabaseDriver`：项目已排除 MyBatis-Flex 传递引入的 Spring Batch；重新导入 Maven 并清理构建。
- 组件保存返回 409：页面数据已被其他人修改，刷新后重试。
- AI 返回 `RULE_FALLBACK`：检查模型 Key、网络和结构化输出警告，规则结果仍需人工确认。
- 仓库不可用：在 AI 页面切换单文件上传，不会阻断草稿生成。
- 刷新 Vue 子路由 404：Nginx 缺少 `try_files ... /index.html`。
