# Component Hub（组件中心）

Component Hub 是企业内部前端组件发现、阅读、录入和维护平台。当前工程采用单 Maven 模块，通过 Java package 划分认证、组件、分类、仓库、AI 和文件业务边界；部署时只需要一个 Spring Boot JAR 和一个 Vue 静态目录。

## 技术栈

- 后端：JDK 21、Spring Boot 3.5、Spring Security、MyBatis-Flex、Oracle、JGit、Apache Tika
- AI：Spring AI OpenAI Starter、DeepSeek OpenAI 兼容接口，默认模型 `deepseek-chat`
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

## 自动草稿定时任务

默认关闭，配置在 `component-hub.ai.auto-draft`：

```yaml
component-hub:
  ai:
    auto-draft:
      enabled: false        # 开关
      cron: "0 0 3 * * *"   # 默认每天凌晨 3 点
      overwrite: SKIP       # SKIP=同名组件跳过；OVERWRITE=覆盖
      max-components: 20    # 每个仓库单次最多处理数量
      system-user-id: 0     # 落库与审计使用的系统用户
```

任务会遍历所有启用的仓库，先由模型通过 `scan_repo_files` 工具识别组件入口（失败时回退到 `index.vue` 目录扫描），再逐个生成组件草稿并保存；已发布组件按 `overwrite` 策略决定是否覆盖，同一提交号处理成功后会增量跳过。生产可用 `COMPONENT_HUB_AUTO_DRAFT_ENABLED`、`COMPONENT_HUB_AUTO_DRAFT_CRON`、`COMPONENT_HUB_AUTO_DRAFT_OVERWRITE`、`COMPONENT_HUB_AUTO_DRAFT_MAX_COMPONENTS` 环境变量覆盖。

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
      - code: deepseek-chat
        name: DeepSeek Chat
        enabled: true
      - code: deepseek-reasoner
        name: DeepSeek Reasoner
        enabled: true
```

- `enabled: false` 的模型不会出现在列表中；列表为空时回退到 `spring.ai.openai.chat.options.model`（默认 `deepseek-chat`）。
- AI 解析页的“解析模型”下拉由前端调用 `GET /admin/ai/tasks/config` 动态获取，选项来自上面的配置，不是写死的；提交任务时携带选中的 `modelName`，后端校验模型已配置后才发起调用。

### API Key 与多 Key 配置

兼容旧配置 `spring.ai.openai.api-key`（单个），同时支持 `component-hub.ai.api-keys` 列表配置多个 Key：

```yaml
component-hub:
  ai:
    api-keys:
      - ${spring.ai.openai.api-key}
      - ${COMPONENT_HUB_AI_API_KEY_2:}
      - ${COMPONENT_HUB_AI_API_KEY_3:}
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

生产或企业内网部署使用 `application-prod.yml` 和环境变量覆盖：

```powershell
$env:COMPONENT_HUB_DB_URL = "jdbc:oracle:thin:@//oracle.internal:1521/COMPONENTPDB"
$env:COMPONENT_HUB_DB_USERNAME = "COMPONENT_HUB"
$env:COMPONENT_HUB_DB_PASSWORD = "<从密钥系统注入>"
$env:COMPONENT_HUB_JWT_SECRET = "<至少 32 字节>"
$env:COMPONENT_HUB_AI_BASE_URL = "http://<企业内网 OpenAI 兼容模型地址>"
$env:COMPONENT_HUB_AI_API_KEY = "<从密钥系统注入>"
$env:COMPONENT_HUB_AI_API_KEYS = "<Key1>,<Key2>,<Key3>"   # 多 Key
$env:COMPONENT_HUB_AI_MODEL = "<模型名称>"
$env:COMPONENT_HUB_AI_MODEL_LABEL = "<模型显示名>"
$env:COMPONENT_HUB_AI_KEY_COOLDOWN = "10m"
```

当前 `application.yml` 中的数据库密码、JWT Secret 和模型 Key 只允许用于本机开发，不可用于生产或提交到公共 Git 仓库。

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

示例入口：

```text
src/components/Button/index.vue
```

数据库中的“基础组件库”仓库配置会指向该本地仓库。生产配置默认禁止 `file://`，必须使用企业 Git 服务地址。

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
