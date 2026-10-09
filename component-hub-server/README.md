# Component Hub Server

Component Hub Server 是“企业组件资产中心”的后端服务，提供登录认证、公开组件文档、组件录入与发布、分类管理、系统仓库配置、文件管理、浏览统计和 AI 组件解析等能力。

工程采用**单 Maven 模块 + 业务 package 分区**的结构。部署时只生成一个 Spring Boot JAR，避免当前业务规模下多模块带来的依赖管理和启动复杂度，同时通过清晰的 package 边界保持代码可维护性。

> 安全提示：`application.yml` 是本机开发配置，可能包含本地数据库凭据和模型密钥。README 不重复记录这些敏感值。生产环境必须使用 `application-prod.yml` 和环境变量注入配置，禁止直接复用本机密钥。

## 1. 核心能力

- JWT 登录、注册、用户资料和角色权限控制。
- 首页统计、公开组件查询、组件详情和浏览量统计。
- 组件草稿、聚合编辑、预览、发布、逻辑删除和乐观锁控制。
- Attributes、Events、Slots、Methods、CSS Variables、Dependencies、示例、标签和图片等结构化文档。
- 分类新增、编辑、启停、前台可见和分类下组件查询。
- 业务系统与 Git 仓库配置、JGit 连接检测和仓库缓存。
- 图片上传、AI 来源文件上传、本地文件存储和文件安全校验。
- 仓库优先、单文件兜底的 AI 组件解析。
- 异步 AI 任务、SSE 进度推送、规则解析兜底和审计日志。

## 2. 技术栈

| 类别 | 技术与版本 | 用途 |
| --- | --- | --- |
| 语言与运行时 | Java 21 | 后端运行时；部分 AI 调用和 SSE 心跳使用虚拟线程 |
| Web 框架 | Spring Boot 3.5.16、Spring MVC | REST API、参数校验、统一异常处理 |
| 安全框架 | Spring Security、OAuth2 Resource Server、Nimbus JWT | HS256 JWT 签发、解析和接口鉴权 |
| 密码 | BCrypt | 用户密码不可逆散列，强度参数为 10 |
| 数据访问 | MyBatis-Flex 1.11.1、MyBatis Mapper XML | Service 只做业务编排；查询与写入统一由 Mapper 承担，复杂 SQL 放在 XML |
| 数据库 | Oracle 11g 兼容基线；本机 Oracle AI Database 26ai Free | 业务数据、AI 任务、审计和统计数据持久化 |
| JDBC 驱动 | Oracle `ojdbc11` 23.26.2.0.0 | Oracle JDBC 连接 |
| AI 客户端 | Spring AI 1.1.7 OpenAI Starter | 调用 OpenAI 兼容的模型服务 |
| 默认模型 | DeepSeek V4.1 Flash `deepseek-flash` | 生成结构化组件文档草稿，可选 V4 Pro `deepseek-v4-pro` |
| Git | JGit 6.10 | 仓库检测、克隆、更新、分支切换和提交号读取 |
| 文件解析 | Apache Tika 3.2.3 | 单文件内容识别与文本抽取 |
| API 文档 | Springdoc OpenAPI 2.8.17 | Swagger UI 和 OpenAPI JSON |
| 运维 | Spring Boot Actuator | 健康检查 |
| 测试 | JUnit 5、Spring Boot Test、Spring Security Test | 单元测试和安全接口测试 |

项目使用 `spring-ai-starter-model-openai`，原因是当前模型只提供 **OpenAI 兼容协议**，没有 DashScope 协议，因此不依赖 Spring AI Alibaba 的 DashScope 适配器。若企业内网模型同样兼容 OpenAI Chat Completions，只需替换 Base URL、API Key 和模型名。

## 3. 运行环境

### 3.1 必需环境

| 环境 | 要求 |
| --- | --- |
| JDK | 21，确保 `java -version` 和 Maven 使用同一 JDK |
| Maven | 3.9+ 推荐，能够访问已配置的 Maven 仓库或企业 Nexus |
| Oracle | 生产内网 Oracle 11g；本机可使用 Oracle AI Database 26ai Free |
| 数据库服务 | 本机默认连接 PDB `FREEPDB1.localdomain`，监听端口 `1521` |
| 文件目录 | 上传目录和仓库缓存目录必须存在或允许服务进程创建，并具有读写权限 |
| 模型网络 | 使用 DeepSeek 时需访问外网；生产内网可切换为企业 OpenAI 兼容地址 |

### 3.2 本机默认目录

```text
D:/Codex/ComponentHub/data/uploads       图片和 AI 单文件
D:/Codex/ComponentHub/data/repositories  JGit 仓库缓存
```

目录由以下配置控制：

```yaml
component-hub:
  storage:
    upload-dir: <上传目录>
    repository-cache-dir: <仓库缓存目录>
```

### 3.3 CDB、PDB 与业务 Schema

- **CDB** 是 Oracle 容器数据库，负责承载一个或多个 PDB，通常用于数据库实例级管理。
- **PDB** 是可插拔数据库，业务用户、业务表和数据通常创建在 PDB 中。
- 本项目连接的是 `FREEPDB1.localdomain` PDB，而不是根容器。
- `COMPONENT_HUB` 是该 PDB 中的业务 Schema/用户，所有项目表均属于该 Schema。

本机 Oracle 的完整安装信息参见：

```text
D:\Oracle\product\26ai\Oracle-Local-Installation.md
```

## 4. 工程结构与架构设计

```text
component-hub-server/
├─ db/oracle/                     Oracle 结构 DDL 与测试数据 DML 脚本（ddl/ 与 dml/）
├─ sample-repository/             本地 Git/AI 功能验收仓库
├─ src/main/resources/
│  ├─ application.yml             本机开发配置
│  └─ application-prod.yml        生产环境变量配置
├─ src/main/java/com/company/componenthub/
│  ├─ auth/                       认证、JWT、当前用户和角色
│  ├─ component/                  公开组件文档与后台组件维护
│  ├─ category/                   分类管理
│  ├─ repository/                 系统 Git 仓库配置
│  ├─ ai/                         模型网关、任务、SSE、规则兜底
│  ├─ file/                       文件元数据与本地存储
│  ├─ common/                     统一响应、审计和业务异常
│  ├─ config/                     Security、异步线程池、TraceId、异常处理
│  └─ ComponentHubApplication.java
└─ pom.xml
```

### 4.1 单模块与 package 边界

当前工程没有拆分成多个 Maven 子模块，原因如下：

- 所有业务能力作为同一个服务部署，不需要独立发布或独立扩容。
- 认证、组件、分类、仓库和 AI 之间存在较多同步调用，单模块事务和调试更直接。
- 当前 `ModelGateway` 只有一个 OpenAI 兼容实现，独立 AI 模块不会带来实际复用收益。
- 单模块只产生一个 JAR，降低本地运行、部署和故障排查成本。

业务隔离通过 package 完成。一个相对完整的业务 package 通常包含：

```text
api/             请求与响应 DTO
controller/      HTTP 接口层
application/     业务编排和事务边界
domain/          领域对象（按需使用）
infrastructure/  Mapper 或外部资源适配（按需使用）
```

### 4.2 请求链路

```mermaid
flowchart LR
    FE[Vue 前端或 API 调用方] --> FILTER[TraceId 与 Spring Security]
    FILTER --> CTRL[Controller]
    CTRL --> APP[Application Service]
    APP --> MAPPER[MyBatis-Flex Mapper]
    MAPPER --> XML[Mapper XML / QueryWrapper]
    XML --> DB[(Oracle PDB)]
    APP --> FILE[本地文件系统]
    APP --> GIT[JGit 仓库缓存]
    APP --> AI[ModelGateway / Spring AI]
    AI --> MODEL[OpenAI 兼容模型服务]
```

### 4.3 关键设计约定

- **统一响应**：所有普通 API 返回 `{code,message,data,traceId}`。
- **TraceId**：`TraceIdFilter` 为每次请求生成 TraceId，同时写入响应头 `X-Trace-Id` 和日志 MDC。
- **事务**：组件基础信息及其标签、Props、Events、Slots、Methods、CSS Variables、Dependencies、示例和图片关系在同一事务中保存。
- **草稿与发布**：草稿至少要求组件名称和英文名；分类、系统、部门、版本和维护人等在发布时校验。
- **组件类型**：数据库只接受 `BASE`（基础组件）和 `BUSINESS`（业务组件）。
- **逻辑删除**：主要业务表使用 `DELETED` 字段，查询默认排除已删除数据。
- **乐观锁**：可编辑表使用 `VERSION_LOCK`，更新时校验版本，避免多人编辑互相覆盖。
- **部门数据权限**：维护者只能操作本人部门数据，管理员可以操作全部部门数据；部门范围由 JWT 和数据库推导。
- **数据访问边界**：Controller 不访问数据库，Service 中不使用 `JdbcTemplate` 或内嵌 SQL，SQL 统一放入 Mapper XML；简单条件查询也可使用 MyBatis-Flex `QueryWrapper`。
- **SQL 风格**：Mapper XML 中的 SQL 关键字、表名、字段名和别名统一使用小写；业务枚举字符串保持数据库定义值。
- **Oracle 11g 兼容**：不使用 Identity、`offset/fetch`、JSON SQL 函数等新版本特性；分页采用双层 `rownum`。
- **主键非空**：所有业务表的 `id` 都是非空主键。代码新增记录时必须显式写入 `seq_xxx.nextval`，不能省略主键后依赖触发器兜底。
- **CLOB**：组件指南、示例源码、AI JSON 和预览源码包统一通过 `StringClobTypeHandler` 绑定。

## 5. 认证与权限

### 5.1 JWT

- 登录成功后由服务端使用 HS256 签发 JWT。
- JWT 默认有效期为 8 小时，不提供刷新令牌。
- JWT 包含用户 ID、工号、姓名、部门和角色信息。
- 前端通过 `Authorization: Bearer <token>` 访问受保护接口。
- 服务端不使用 HTTP Session，接口保持无状态。

### 5.2 角色

| 角色 | 权限 |
| --- | --- |
| `ADMIN` | 访问后台并维护所有部门数据 |
| `MAINTAINER` | 访问后台，只维护本人所属部门的数据 |
| `USER` | 使用公开页面，访问 `/api/admin/**` 返回 403 |
| 游客 | 访问公开组件、首页、文件、登录和注册接口 |

本地种子账号定义在 `dml/seed-data.sql`。默认开发账号只用于本机验收，生产环境部署前必须删除、禁用或重置。

## 6. 数据库

### 6.1 初始化与升级方式

当前项目**没有集成 Flyway 或 Liquibase**，数据库脚本需要按顺序手工执行。脚本不是为重复执行设计的，同一环境每个脚本只执行一次；内网重装时先执行 `ddl/rollback.sql` 清空表与序列，再执行建表和数据脚本。

```text
db/oracle/ddl/rollback.sql  回退：清空全部表与序列
db/oracle/ddl/schema.sql    建表结构（含表和字段注释）
db/oracle/dml/seed-data.sql 测试数据
```

作用说明：

| 脚本 | 作用 |
| --- | --- |
| `ddl/rollback.sql` | 回退脚本：清空全部业务表与序列，用于内网整体重装 |
| `ddl/schema.sql` | 建表结构：基础表、组件及文档表、AI 解析、文件、图片、标签、审计等，含表和字段注释，并在末尾做序列完整性修复 |
| `dml/seed-data.sql` | 测试数据：部门、系统、分类、示例组件及其属性/事件/示例、角色、用户、用户角色 |

SQL*Plus 示例：

```sql
-- 先使用 COMPONENT_HUB 用户连接到 FREEPDB1.localdomain，再依次执行：
@D:/Codex/ComponentHub/component-hub-server/db/oracle/ddl/schema.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/dml/seed-data.sql
```

内网重装时先清空再重建：

```sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/ddl/rollback.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/ddl/schema.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/dml/seed-data.sql
```

执行中文脚本前，Windows PowerShell 可设置：

```powershell
$env:NLS_LANG = "SIMPLIFIED CHINESE_CHINA.AL32UTF8"
```

### 6.2 表清单与作用

当前最终结构共 26 张表。

#### 用户、权限与业务归属

| 表名 | 作用 | 主要关系或说明 |
| --- | --- | --- |
| `SYS_DEPARTMENT` | 企业部门基础数据 | 用户、系统、分类和组件的数据权限边界 |
| `SYS_USER` | 登录用户 | 通过 `DEPT_ID` 归属部门，密码保存为 BCrypt Hash |
| `SYS_ROLE` | 角色字典 | 当前使用 `ADMIN`、`MAINTAINER`、`USER` |
| `SYS_USER_ROLE` | 用户与角色关系 | 用户、角色多对多中间表 |
| `BIZ_SYSTEM` | 使用或维护组件的业务系统 | 归属部门；组件和仓库配置引用该表 |

#### 分类与组件主数据

| 表名 | 作用 | 主要关系或说明 |
| --- | --- | --- |
| `COMPONENT_CATEGORY` | 组件分类 | 区分 `BASE`、`BUSINESS`，支持启停、前台可见、图标、备注和排序 |
| `COMPONENT` | 组件主表 | 保存名称、英文名、类型、分类、系统、部门、版本、状态、说明、浏览量和发布时间 |
| `COMPONENT_TAG` | 标签字典 | 标签名称去重 |
| `COMPONENT_TAG_REL` | 组件与标签关系 | 组件、标签多对多中间表 |
| `COMPONENT_IMAGE` | 组件与图片关系 | 区分 `COVER` 和 `SCREENSHOT`，保存展示顺序 |

`COMPONENT` 是组件聚合根。草稿状态为 `DRAFT`，正式发布状态为 `PUBLISHED`。公开接口只展示已发布且未删除的数据。

#### 结构化组件文档

| 表名 | 作用 | 对应录入区域 |
| --- | --- | --- |
| `COMPONENT_PROP` | 组件属性、类型、默认值、必填和可选值 | Attributes |
| `COMPONENT_EVENT` | 事件、回调参数、触发时机和返回类型 | Events |
| `COMPONENT_SLOT` | 插槽、作用域参数和回退内容 | Slots |
| `COMPONENT_METHOD` | 对外方法、参数、返回类型和异步标识 | Methods |
| `COMPONENT_CSS_VAR` | 可覆盖的 CSS 变量、默认值和作用域 | CSS Variables |
| `COMPONENT_DEPENDENCY` | 运行、同级或样式依赖及版本范围 | Dependencies |
| `COMPONENT_EXAMPLE` | 示例标题、框架、说明和源码 | 示例代码 |
| `COMPONENT_PREVIEW` | Vue 入口、受限源码包、默认插槽和运行警告 | 动态预览 |

这些表都通过 `COMPONENT_ID` 关联 `COMPONENT`，并使用 `SORT_NO` 控制文档展示顺序。

#### 文件、仓库与 AI

| 表名 | 作用 | 主要关系或说明 |
| --- | --- | --- |
| `FILE_OBJECT` | 文件元数据 | 保存存储键、原始文件名、MIME、大小、SHA-256、文件类型和状态；实际内容在文件系统 |
| `SYSTEM_REPOSITORY` | 业务系统的 Git 仓库配置 | 一个系统一条仓库配置，保存地址、默认分支、路径别名、启停和备注 |
| `AI_PARSE_TASK` | AI 解析任务 | 保存来源类型、状态、阶段、进度、系统、组件类型、入口、分支、模型和错误信息 |
| `AI_PARSE_SOURCE` | AI 解析来源摘要 | 保存仓库/文件摘要、提交号、文件 ID 和上下文 Hash；不保存完整 Prompt |
| `AI_PARSE_RESULT` | AI 解析结果 | 保存结构化组件草稿 JSON、置信度、警告和生成模式 |

#### 统计与审计

| 表名 | 作用 | 主要关系或说明 |
| --- | --- | --- |
| `COMPONENT_VIEW_DAILY` | 组件每日浏览统计 | 以组件和日期唯一，辅助趋势分析 |
| `AUDIT_LOG` | 关键操作审计 | 保存用户、动作、目标、结果、TraceId 和简要信息 |
| `AUTO_DRAFT_LOG` | 自动草稿执行日志 | 保存系统、Git 提交号、执行状态、生成数量、跳过的非组件文件数量和错误摘要 |
| `AUTO_DRAFT_SETTING` | 自动草稿定时扫描开关 | 单行配置（主键固定为 1），管理端页面可运行时切换，配置文件的 `enabled` 只作为初始值 |

### 6.3 通用字段

多数业务表包含以下字段：

| 字段 | 说明 |
| --- | --- |
| `ID` | 非空主键；新增数据显式使用对应的 Oracle Sequence 取值 |
| `CREATED_BY`、`CREATED_AT` | 创建人和创建时间 |
| `UPDATED_BY`、`UPDATED_AT` | 更新人和更新时间 |
| `DELETED` | 逻辑删除标记，`0` 正常、`1` 删除 |
| `VERSION_LOCK` | 乐观锁版本号 |

### 6.4 Oracle 11g 与主键约定

- DDL 中 `id number(19) primary key` 本身即不允许 `null`。
- 每张可新增业务表都有对应的 `seq_<table>.nextval`。
- Mapper XML 的每条 `insert` 都必须在字段列表中写出 `id`，并在值列表中显式使用对应 Sequence。
- DDL 保留 `before insert` Trigger 只用于兼容历史脚本或人工导入，不作为应用代码生成主键的正常路径。
- 不通过“插入后按用户名或最大 ID 回查”的方式获取主键，避免并发任务拿错记录。
- Oracle 11g 分页统一使用 `rownum` 包装查询，不使用 12c 才提供的 `offset ... fetch`。

## 7. AI 组件解析

### 7.1 总体策略

AI 解析遵循“**仓库优先，单文件兜底**”：

- 系统配置了可用仓库时，优先从仓库读取入口和相邻依赖文件。
- 没有仓库或不方便访问仓库时，允许上传单个组件文件。
- 模型不可用、响应不合法或超过重试限制时，使用 `RuleDraftParser` 生成基础草稿。
- 无论模型生成还是规则兜底，结果都只是草稿，必须由维护者检查后才能发布。

### 7.2 仓库解析流程

AI 组件解析页面的仓库模式通过点击上传选择组件入口，不需要手工填写路径。
上传文件后，服务端按文件名和源码内容在所选分支中唯一匹配入口，再读取仓库中的 import 关联依赖。
Windows 与 Linux 的换行差异以及 UTF-8 BOM 不影响匹配；本地未提交的修改需要先同步到所选分支。
若没有匹配项，或存在多个同名且内容相同的入口，任务会给出明确提示，也可改用单文件上传。
上传接口为 `POST /api/admin/ai/tasks/repository/upload`（multipart），参数为
`systemId`、`componentType`、`branch`、`modelName`、`guidance` 和 `file`；旧路径接口保留兼容已有调用方。

```mermaid
flowchart TD
    A[创建 REPOSITORY 任务] --> B[读取系统仓库配置]
    B --> C[JGit 克隆或复用 system-id 缓存]
    C --> D[切换分支并 pull]
    D --> E[按入口路径或文件名定位组件]
    E --> F[读取入口及三层范围内相邻代码文件]
    F --> G[按最大上下文容量裁剪]
    G --> H[调用 OpenAI 兼容模型]
    H --> I[清理并校验结构化 JSON]
    I --> J[写入 AI_PARSE_RESULT]
    J --> K[前端带入组件录入页人工确认]
```

仓库缓存目录规则：

```text
<repository-cache-dir>/system-<systemId>
```

当前支持读取的上下文扩展名包括 `.vue`、`.ts`、`.tsx`、`.js`、`.jsx`、`.json`、`.md`、`.txt`。单个相邻文件超过 256 KB 时跳过；总上下文默认最多 2 MB。

开发环境可通过 `component-hub.git.allow-local-file-repositories=true` 使用 `file://` 仓库。生产配置默认关闭本地仓库协议。私有仓库可在系统仓库配置中录入 `username` 与 `access_token`，克隆、拉取与连接检测时会自动注入 JGit 认证凭据；令牌仅服务端存储与使用，查询接口只回传是否已配置（`hasAccessToken`），不返回原始令牌。

### 7.3 单文件解析流程

1. 校验扩展名、文件大小和实际内容类型。
2. 将文件保存到本地上传目录，并在 `FILE_OBJECT` 中登记为 `AI_SOURCE`。
3. 使用 Apache Tika 抽取文本。
4. 将文本裁剪到最大上下文容量。
5. 与仓库模式共用模型生成、JSON 校验、规则兜底和结果持久化流程。

AI 文件默认最大 10 MB，支持：

```text
md, txt, doc, docx, pdf, json, vue, ts, tsx, js, jsx
```

单文件缺少完整依赖上下文，因此结果会附带人工检查警告。

### 7.4 模型调用与结构化输出

`ModelGateway` 定义模型边界，当前实现为 `DeepSeekModelGateway`：

```text
AiTaskService -> ModelGateway -> DeepSeekModelGateway -> Spring AI ChatClient
```

模型输出目标包括：

- 基础信息、摘要、使用说明、无障碍说明、兼容性说明和标签。
- Props、Events、Slots、Methods、CSS Variables、Dependencies。
- 示例代码。
- 可运行的 Vue 3 预览源码包；仓库模式会收集入口及相邻依赖，单文件模式只保存上传文件。

调用策略：

- 默认模型 `deepseek-flash`（V4.1 Flash），可选 `deepseek-v4-pro`（V4 Pro），温度 `0.2`。
- 两个 V4 模型显式使用 `thinking.type=disabled`，避免默认思考模式要求回传 `reasoning_content` 与现有 Spring AI 仓库工具调用链不兼容；其他企业模型不附加此参数。
- 单任务总超时默认 180 秒。
- 模型最多尝试 2 次。
- AI 解析页面只展示后端配置并启用的模型，API Key 不会下发到前端。
- 多个 API Key 按“当前 Key 优先”使用；遇到 401、402、429、额度不足、余额不足或限流时自动切换下一把。
- 失败 Key 默认冷却 10 分钟，冷却状态保存在当前服务进程内，服务重启后重新开始检测。
- 模型返回 Markdown JSON 代码块时会自动剥离代码块。
- `optionalValues`、回调参数等字段返回数组或对象时会转换为文本。
- 组件类型统一为用户选择的 `BASE` 或 `BUSINESS`，防止模型自造枚举导致数据库约束失败。
- 解析失败时生成模式为 `RULE_FALLBACK`；正常模型结果为 `MODEL`。

源码上下文会被发送到所配置的模型服务。企业代码不得发送给未获授权的外部模型；生产环境应把 Base URL 切换到经过审批的企业内网 OpenAI 兼容服务。

动态预览不会让模型重新生成一个相似组件，而是编译 AI 读取到的真实 Vue SFC。前端通过 sandbox iframe 隔离 DOM、Cookie 和父页面脚本，只向沙箱传递 Props、Slots 和 Events 配置；首期预置 `vue`、`element-plus`，其他外部包会显示人工接入警告。源码包限制为 30 个文件、总计 1 MB，并随组件草稿事务保存。

### 7.5 预览第三方依赖构建

预览需要用到仓库中的第三方包时，后端可安装仓库依赖并调用 esbuild，把浏览器可执行产物合并进预览包。由于仓库内容和 npm 依赖都不应视为可信输入，此能力默认拒绝执行外部命令：

```yaml
component-hub:
  preview:
    bundle:
      enabled: true
      trusted-build-environment: false
      executable: ""
      install-dependencies: true
```

- 默认 `trusted-build-environment=false`：组件本体仍可预览，未预置的第三方依赖按空实现降级并显示提示。
- 只有服务部署在独立、低权限、可丢弃的构建容器或沙箱中时，才设置 `COMPONENT_HUB_PREVIEW_TRUSTED_BUILD_ENVIRONMENT=true`。该开关只是运维确认，不会自行创建隔离环境。
- 生产环境建议通过 `COMPONENT_HUB_PREVIEW_BUNDLE_EXECUTABLE` 显式指定受控的 esbuild 绝对路径；留空时会探测仓库的 `node_modules/.bin/esbuild`。
- npm、pnpm、yarn 和自定义安装命令都会附加 `--ignore-scripts`，子进程只继承必要环境变量，超时或线程中断时会强制回收进程树。
- 不需要自动安装时设置 `install-dependencies=false`；已有 `node_modules` 仍可用于打包。开启自动安装后，`package.json` 或锁文件变化会使安装标记失效并重新安装。

### 7.6 异步任务与 SSE

AI 任务使用容量受限的线程池：

```text
默认工作线程：2
默认排队容量：20
默认总超时：180 秒
```

任务状态包括：

```text
PENDING -> RUNNING -> COMPLETED
                   -> FAILED
                   -> CANCELLED
                   -> TIMEOUT
```

SSE 地址：

```text
GET /api/admin/ai/tasks/{taskId}/events
```

主要事件：

| 事件 | 含义 |
| --- | --- |
| `task-status` | 订阅后返回当前任务状态 |
| `task-started` | 任务开始 |
| `stage-progress` | 阶段和进度变化 |
| `warning` | 规则兜底或人工检查提示 |
| `task-completed` | 任务完成 |
| `task-failed` | 失败或取消 |
| `heartbeat` | 每 15 秒心跳，保持代理连接 |

前端在 SSE 失败时可以通过任务状态接口轮询。Nginx 等反向代理必须关闭 SSE 缓冲并将读取超时设置为大于 AI 总超时。

## 8. 文件管理

### 8.1 图片

- 支持 `jpg`、`jpeg`、`png`、`webp`、`gif`。
- 单张最大 5 MB。
- 每个组件最多关联 6 张图片。
- 同时校验扩展名、Tika 检测的实际 MIME 和允许的 MIME。
- 第一张关系图片作为 `COVER`，其他图片作为 `SCREENSHOT`。

### 8.2 存储方式

- `FILE_OBJECT` 只保存元数据和存储键。
- 文件内容保存在 `component-hub.storage.upload-dir`。
- 存储实现通过 `FileStorageService` 抽象，当前实现为 `LocalFileStorageService`。
- 删除文件前检查组件图片引用，已被组件使用的文件不能删除。

## 9. 配置说明

### 9.1 本机配置

主要配置文件：

```text
src/main/resources/application.yml
```

| 配置项 | 说明 |
| --- | --- |
| `server.port` | HTTP 端口，默认 8080 |
| `spring.datasource.*` | Oracle URL、Schema 用户和密码 |
| `spring.datasource.hikari.*` | HikariCP 连接池参数 |
| `spring.ai.openai.base-url` | OpenAI 兼容模型 Base URL |
| `spring.ai.openai.api-key` | 模型 API Key |
| `spring.ai.openai.chat.options.model` | 模型名称 |
| `component-hub.auth.jwt-secret` | HS256 JWT Secret |
| `component-hub.auth.token-validity` | JWT 有效期 |
| `component-hub.storage.upload-dir` | 上传文件目录 |
| `component-hub.storage.repository-cache-dir` | JGit 缓存目录 |
| `component-hub.git.allow-local-file-repositories` | 是否允许 `file://` 仓库 |
| `component-hub.ai.task-timeout` | AI 单任务总超时 |
| `component-hub.ai.max-context-bytes` | 发送模型的最大上下文字节数 |
| `component-hub.ai.worker-count` | AI 工作线程数 |
| `component-hub.ai.queue-capacity` | AI 排队容量 |
| `component-hub.ai.models` | AI 页面允许选择的模型白名单、名称和启停状态 |
| `component-hub.ai.api-keys` | 仅后端可见的 API Key 池 |
| `component-hub.ai.key-cooldown` | 额度或限流 Key 的冷却时间 |

本地模型和密钥池配置示例：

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
    api-keys:
      - ${COMPONENT_HUB_AI_API_KEY}
      - ${COMPONENT_HUB_AI_API_KEY_2:}
      - ${COMPONENT_HUB_AI_API_KEY_3:}
    key-cooldown: 10m
```

API Key 只允许配置在后端 YAML、外部配置中心、环境变量或密钥系统中，不提供前端录入入口，也不会通过模型配置接口返回。生产环境可以使用逗号分隔的 `COMPONENT_HUB_AI_API_KEYS` 注入多个 Key。

### 9.2 生产配置

生产文件 `application-prod.yml` 使用以下环境变量：

```text
COMPONENT_HUB_DB_URL
COMPONENT_HUB_DB_USERNAME
COMPONENT_HUB_DB_PASSWORD
COMPONENT_HUB_JWT_SECRET
COMPONENT_HUB_AI_BASE_URL
COMPONENT_HUB_AI_API_KEY
COMPONENT_HUB_AI_MODEL
COMPONENT_HUB_AI_MODEL_LABEL
COMPONENT_HUB_AI_PRO_MODEL
COMPONENT_HUB_AI_PRO_MODEL_LABEL
COMPONENT_HUB_UPLOAD_DIR
COMPONENT_HUB_REPOSITORY_CACHE_DIR
```

默认 Flash / Pro 的 ID 分别为 `deepseek-flash` / `deepseek-v4-pro`。已有 `COMPONENT_HUB_AI_MODEL` 环境变量会覆盖默认值，升级部署时必须同步移除或替换旧模型 ID。模型选项由后端配置接口下发，无需在前端硬编码。

生产启动前应确认：

- JWT Secret 足够长且来自密钥管理系统。
- 数据库和 AI Key 不写入镜像或启动脚本明文。
- 上传目录和仓库缓存目录已挂载持久化磁盘。
- 禁止 `file://` 仓库。
- 企业内网模型地址支持 OpenAI Chat Completions。

## 10. 本地启动

### 10.1 启动前检查

```powershell
java -version
mvn -version
Test-NetConnection localhost -Port 1521
```

确认：

- Oracle Listener 和 PDB 已启动。
- 数据库脚本已按顺序执行。
- `application.yml` 中的数据库连接可用。
- 上传和仓库目录可写。
- 若要测试模型解析，模型 API Key 和网络可用。

### 10.2 开发模式启动

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn spring-boot:run
```

也可以直接在 IntelliJ IDEA 中运行：

```text
com.company.componenthub.ComponentHubApplication
```

### 10.3 构建并启动 JAR

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn clean test
mvn clean package
java -jar .\target\component-hub-server-0.1.0-SNAPSHOT.jar
```

修改端口：

```powershell
java -jar .\target\component-hub-server-0.1.0-SNAPSHOT.jar --server.port=18080
```

### 10.4 验证服务

```powershell
Invoke-RestMethod http://localhost:8080/actuator/health
```

常用地址：

| 地址 | 用途 |
| --- | --- |
| `http://localhost:8080/actuator/health` | 健康检查 |
| `http://localhost:8080/swagger-ui.html` | Swagger UI |
| `http://localhost:8080/v3/api-docs` | OpenAPI JSON |

## 11. 主要 API

| 分组 | 基础路径 | 说明 |
| --- | --- | --- |
| 认证 | `/api/auth` | 登录、注册、当前用户资料 |
| 首页 | `/api/home` | 概览、最近组件、热门组件 |
| 公开目录 | `/api/public` | 部门、系统、分类、组件列表、详情、浏览记录 |
| 后台组件 | `/api/admin/components` | 列表、编辑详情、预览、创建、更新、发布、删除 |
| 分类 | `/api/admin/categories` | 分类树、新增、更新、分类下组件 |
| 仓库 | `/api/admin/system-repositories` | 列表、按系统查询、新增、更新和连接检测 |
| 文件 | `/api/admin/files` | 图片上传和文件删除 |
| AI | `/api/admin/ai/tasks` | 仓库任务、文件任务、状态、结果、SSE 和取消 |

统一响应示例：

```json
{
  "code": "OK",
  "message": "success",
  "data": {},
  "traceId": "c2f68e09cc3d4c99bb38ff80c82b135e"
}
```

HTTP 状态通常使用：400 参数错误、401 未登录、403 无权限、404 数据不存在、409 乐观锁或唯一键冲突、422 业务校验失败、500 未处理异常。

## 12. 测试

执行全部后端测试：

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn test
```

当前测试主要覆盖：

- 规则解析器识别组件属性和事件。
- 模型 JSON 数组字段兼容和组件类型归一化。
- Spring Security 的公开、未登录和无权限访问行为。

提交或部署前至少执行：

```powershell
mvn clean test
mvn clean package
```

## 13. 生产部署

### 13.1 环境变量示例

```powershell
$env:COMPONENT_HUB_DB_URL = "jdbc:oracle:thin:@//oracle.internal:1521/COMPONENTPDB"
$env:COMPONENT_HUB_DB_USERNAME = "COMPONENT_HUB"
$env:COMPONENT_HUB_DB_PASSWORD = "<从密钥系统注入>"
$env:COMPONENT_HUB_JWT_SECRET = "<至少 32 字节的随机 Secret>"
$env:COMPONENT_HUB_AI_BASE_URL = "http://model.internal.example"
$env:COMPONENT_HUB_AI_API_KEY = "<从密钥系统注入>"
$env:COMPONENT_HUB_AI_MODEL = "<内网模型名称>"
$env:COMPONENT_HUB_UPLOAD_DIR = "D:/component-hub-data/uploads"
$env:COMPONENT_HUB_REPOSITORY_CACHE_DIR = "D:/component-hub-data/repositories"
$env:COMPONENT_HUB_LOG_PATH = "D:/component-hub-logs/component-hub"
$env:COMPONENT_HUB_PREVIEW_TRUSTED_BUILD_ENVIRONMENT = "false"
$env:COMPONENT_HUB_PREVIEW_BUNDLE_EXECUTABLE = "D:/tools/esbuild/esbuild.exe"
```

### 13.2 启动生产 Profile

```powershell
java -jar .\component-hub-server-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

Linux systemd、Windows Service 或容器部署时都应保证：

- 服务异常退出后能够自动拉起。
- JAR、日志、上传目录、仓库缓存目录相互分离。
- 对上传目录和仓库缓存目录做容量监控与定期清理策略。
- `/actuator/health` 可供负载均衡或监控系统探活。
- 日志不输出 API Key、JWT、源码全文、Prompt 或模型完整响应。

生产 Profile 默认把日志写入 `/home/logs/component-hub`：

- `application.log`：完整运行日志，单文件最大 100 MB，保留 30 天。
- `error.log`：仅 ERROR 日志，单文件最大 100 MB，保留 90 天。
- `archive/`：按日期和文件大小滚动后的 gzip 压缩日志。
- 每条日志包含服务名和 HTTP `traceId`，可以用接口响应头 `X-Trace-Id` 定位同一次请求。

首次部署时需要为运行服务的 Linux 用户创建可写目录。假设服务用户为 `component-hub`：

```bash
sudo install -d -o component-hub -g component-hub -m 0750 /home/logs/component-hub
tail -F /home/logs/component-hub/application.log
tail -F /home/logs/component-hub/error.log
```

可以通过 `COMPONENT_HUB_LOG_PATH` 修改完整日志目录，通过 `COMPONENT_HUB_LOG_LEVEL` 和
`COMPONENT_HUB_APP_LOG_LEVEL` 调整根日志级别和应用日志级别。文件日志仅在 `prod` Profile 启用，
本地开发和测试仍输出到控制台。

### 13.3 SSE 反向代理

Nginx 示例：

```nginx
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

## 14. 常见问题

### Oracle 连接时报 `ORA-12514`

确认 JDBC 使用 PDB 服务名。当前本机服务名为 `FREEPDB1.localdomain`，不要误连根容器。

### SQL*Plus 报 `ORA-12638`

这是 Windows Oracle 客户端 NTS 身份验证问题。可以在专用 `TNS_ADMIN` 目录的 `sqlnet.ora` 中设置：

```text
SQLNET.AUTHENTICATION_SERVICES = (NONE)
NAMES.DIRECTORY_PATH = (TNSNAMES, EZCONNECT)
```

不要为解决该问题修改业务账号密码，也不要把管理员凭据写入脚本。

### 启动时报 `batchDataSourceInitializer / Failed to determine DatabaseDriver`

项目已在 `pom.xml` 中排除 MyBatis-Flex 传递引入的 Spring Batch。重新加载 Maven，确认没有旧依赖缓存后执行 `mvn clean test`。

### 保存草稿出现 `CATEGORY_ID` 或 `SYSTEM_ID` 非空错误

说明现有数据库没有执行 `ddl/schema.sql` 中的草稿可空调整语句。执行该脚本后重试。

### 保存草稿出现 `CK_COMPONENT_TYPE`

数据库只接受 `BASE` 或 `BUSINESS`。当前代码会归一化 AI 结果并在保存前校验；确认后端已重启并加载最新代码。

### AI 返回 `RULE_FALLBACK`

依次检查模型 Key、Base URL、网络、模型名、超时和结构化 JSON。规则兜底结果仍可带入录入页，但必须人工检查。

### SSE 没有实时进度

确认代理关闭缓冲、读取超时大于 180 秒，并允许 `text/event-stream` 长连接。前端仍可使用任务状态轮询兜底。

### 仓库连接检测失败

检查仓库 URL、网络、分支和非交互凭据。生产环境默认禁止 `file://`；本地仓库仅用于开发验收。

## 15. 后续演进建议

- 引入 Flyway 或 Liquibase，把手工 SQL 升级改为可追踪的自动迁移。
- 为组件聚合保存、部门数据权限、发布校验和 Oracle 集成补充数据库测试。
- 为私有 Git 仓库实现可审计的凭据提供器，避免依赖运行机器的隐式凭据。
- 对仓库缓存和临时 AI 文件增加定时清理、磁盘配额和监控。
- 根据实际负载拆分前端静态资源和后端 API；只有当业务确实需要独立发布或扩容时，再考虑拆分 Maven 模块或微服务。
