# Component Hub Server

系统功能介绍与操作步骤请阅读 [系统功能与使用说明](docs/系统使用手册.md)。

项目总览、需求、设计、预览实现和测试说明集中在 [docs 文档目录](docs/index.md)。正式部署资料位于 [deploy/production](deploy/production/README.md)，测试资料统一保存到工程根目录的 `test-data/`。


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
| 默认模型 | local：`deepseek-flash`；prod：`Qwen3.6-27B-ascend` | 生成结构化组件文档草稿，prod 可选 `deepseek-v4-flash` |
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
├─ docs/                          项目文档
├─ deploy/production/             正式部署配置和 SQL
├─ db/oracle/                     Oracle 清理、建表、初始化及自动扫描草稿清理脚本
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

本地种子账号定义在 `db/oracle/dml_test.sql`，只用于独立测试库。生产初始化使用 `db/oracle/dml_prod.sql`，管理员资料由内网部署人员填写；登录页面不展示或预填任何默认账号密码。

## 6. 数据库

### 6.1 数据库初始化

数据库统一提供 `db/oracle/rollback.sql`、`ddl.sql`、`dml_prod.sql`、`dml_test.sql` 和 `clear.sql`。`clear.sql` 单独清除自动扫描标记的未发布草稿，执行说明见 [数据库脚本](db/oracle/README.md)。

正式环境按 [生产部署文档](deploy/production/README.md) 执行。空库先执行 `ddl.sql`，再执行 `dml_prod.sql`，脚本已内置初始密码的 BCrypt 哈希，成功后自动提交。清除旧数据并重建时，先停止服务、完成备份，再执行 `rollback.sql`。

本地空测试库可以执行以下示例，已有测试数据的备份清理见 [测试说明](docs/testing.md)。

```sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/ddl.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/dml_test.sql
```

`ddl.sql` 适用于空 schema，两份 DML 仅能选择一份执行，且都要求全部应用表为空。`rollback.sql` 会删除表和序列，DDL 隐式提交，不能事务回滚。内网交付白名单排除 `dml_test.sql`。执行 UTF-8 中文脚本前，为 SQL*Plus 配置相应的客户端字符集。

### 6.2 表清单与作用

当前最终结构共 28 张表。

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
| `AI_MODEL_LEASE` | 多实例模型调用共享租约 | 可选启用，短事务获取与续约，按 owner 释放，不保存凭据或源码 |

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

- local 默认模型 `deepseek-flash`（V4.1 Flash），可选 `deepseek-v4-pro`（V4 Pro）；prod 默认 `Qwen3.6-27B-ascend`，可选 `deepseek-v4-flash`。温度 `0.2`。
- 两个 V4 模型显式使用 `thinking.type=disabled`，避免默认思考模式要求回传 `reasoning_content` 与现有 Spring AI 仓库工具调用链不兼容；其他企业模型不附加此参数。
- 模型调用统一限流：默认并发 1、等待队列 32、排队最长 20 分钟；取得配额后生成最多 10 分钟，运行环境诊断最多 3 分钟。多实例可通过 Oracle `AI_MODEL_LEASE` 共享配额。
- 默认最多尝试 3 次，仅临时网络故障、408/429/5xx 等有限退避重试；内部 SDK 与业务层不再叠加重试。生成超时、取消、上下文超限或格式错误直接结束该阶段。
- 按模型配置上下文窗口、输入上限、输出上限和余量；默认 100000 / 65000 / 8192 / 4096，使用保守的 UTF-8 token 上界估算，并在每个 HTTP 请求发送前校验工具历史。模型实际 token 用量以返回的 usage 为准。
- AI 解析页面只展示后端配置并启用的模型，API Key 不会下发到前端。
- 多个 API Key 按“当前 Key 优先”使用，401/403/402 冷却故障密钥并在总尝试上限内选择其他可用密钥；429 遵守 Retry-After 退避，所有密钥共用模型配额。
- 失败 Key 默认冷却 10 分钟，冷却状态保存在当前服务进程内，服务重启后重新开始检测。
- 模型返回 Markdown JSON 代码块时会自动剥离代码块。
- `optionalValues`、回调参数等字段返回数组或对象时会转换为文本。
- 组件类型统一为用户选择的 `BASE` 或 `BUSINESS`，防止模型自造枚举导致数据库约束失败。
- 解析失败时生成模式为 `RULE_FALLBACK`；正常模型结果为 `MODEL`。

源码上下文会被发送到所配置的模型服务。企业代码不得发送给未获授权的外部模型；生产环境应把 Base URL 切换到经过审批的企业内网 OpenAI 兼容服务。

动态预览使用解析阶段读取的真实 Vue SFC。后端负责源码组装、按需安装依赖、预编译样式和打包第三方 JS，浏览器根据 Vue 主版本加载预置运行时，再通过 SFC loader 在 sandbox iframe 中编译、挂载组件。动态参数、插槽与事件通过消息传递。源码组装阶段限制为 30 个文件、1 MiB，保存阶段限制为包含产物和元数据在内的 40 个文件、4 MiB。

完整的处理顺序、Node 与 Vue 版本选择、模型诊断边界、数据保存、缓存和日志定位见 [组件预览实现说明](docs/component-preview.md)。

模型调度参数模板见 [model-execution.example.properties](config/model-execution.example.properties)。正式网关的生成时限由 `component-hub.ai.execution` 管理，旧 `task-timeout` 和演示 `timeout` 不再包住模型排队过程。已有正式库启用共享限流只需单独补建租约表，无需清库。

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

- 默认 `trusted-build-environment=false`：只依赖预置运行时的组件可预览；缺失的运行依赖明确报告包名和加载阶段，不用空模块伪造组件。样式/资产的可选降级仍单独提示。
- 只有服务部署在独立、低权限、可丢弃的构建容器或沙箱中时，才在实际部署配置中设置 `trusted-build-environment=true`。该开关只是运维确认，不会自行创建隔离环境；目前命令仍由后端进程启动，不是独立 Worker。
- 生产环境用 `executable` 显式指定受控的 esbuild 绝对路径；留空时从依赖所属 package 向 workspace 根目录探测 `node_modules/.bin/esbuild`。`--ignore-scripts` 可能让仓库中的 esbuild 安装后不可用，建议在构建镜像中预置。
- npm、pnpm、Yarn 1 使用 `--ignore-scripts`；Yarn 2+ 使用 `YARN_ENABLE_SCRIPTS=false`，不传已经移除的 CLI 参数。子进程只继承必要环境变量，超时或线程中断时强制回收进程树。Yarn 2+ 预览构建显式采用 `node-modules` linker（当前 esbuild 解析器不支持 PnP）。
- 不需要自动安装时设置 `install-dependencies=false`；已有 `node_modules` 仍可用于打包。开启自动安装后，`package.json` 或锁文件变化会使安装标记失效并重新安装。

内网推荐配置（下列路径均为部署示例，源地址按实际修改）：

可交付模板在 `config/preview-build.example.yml`。`src/main/resources/application*.yml` 是被 Git 忽略的本机配置；部署时需要同步配置或通过 `--spring.config.additional-location=file:/etc/component-hub/preview-build.yml` 加载修改后的模板，不要只复制 JAR 后继续沿用固定 `npm ci` 的旧外部配置。

```yaml
component-hub:
  preview:
    bundle:
      install-command: ""
      registry: http://npm.internal/repository/npm-group/
      npm-userconfig: /etc/component-hub/preview.npmrc
      cache-directory: /home/cloud/component-hub/cache/npm
      log-directory: /home/logs/component-hub/preview-build
      strict-lockfile: false
      executable: /opt/preview-tools/node_modules/.bin/esbuild
```

仓库适配规则：

| 场景 | 严格模式 | 非严格模式 |
| --- | --- | --- |
| npm 锁文件（含 npm-shrinkwrap.json） | `npm ci`；无锁文件使用 `npm install` | `npm install --package-lock=false` |
| pnpm | 有锁文件冻结安装；无锁文件使用 `--no-frozen-lockfile` | `--no-frozen-lockfile` |
| Yarn 1 / Yarn 2+ | 有锁文件分别使用 `--frozen-lockfile` / `--immutable`；无锁文件正常安装 | Yarn 1 使用 `--pure-lockfile`；Yarn 2+ 非冻结安装 |
| packageManager / 多种锁文件 | packageManager 优先；声明与锁文件冲突或多锁且未声明时拒绝 | 多锁未声明时按工作区、现代 Yarn 标记、engines 和稳定优先级自动选择，详见[预览说明](docs/component-preview.md) |
| frontend 子目录 / workspace | 按源码定位所属 package，在所属 workspace 根安装并从 package 解析依赖 | 同左 |
| 老配置固定安装命令 | 隔离预览忽略旧命令，按仓库选择管理器 | 同左，使用预览设置中的内网镜像 |

包管理器和 Node.js 必须在隔离构建环境预先安装，版本与仓库声明一致；不会自动下载/执行仓库指定的任意工具。同一 workspace 中多个 package 引用同一依赖且解析到同一个真实安装位置时可共享打包产物（包含 hoist、pnpm 符号链接）；实际解析位置不同、Bun、不明确的多锁文件会明确提示，不宣称所有仓库都能直接预览。

`registry` 不会直接改写源锁文件里的 `resolved` 地址；Yarn 1 会显式传递 `--registry`（不能仅依赖 npm 或 Yarn 2+ 的环境变量）。私有 scope 的源和认证、CA 证书、生成锁文件时的 `legacy-peer-deps` 等设置放在受控 `npm-userconfig` 中。Yarn 2+ 的认证和 scope 源使用其 `.yarnrc.yml`；仅设置 `npm-userconfig` 不能替代 Yarn 配置。不要关闭 TLS 校验。子进程不会继承服务的任意 token 环境变量，配置文件不要依赖未注入的变量。

### 锁定压缩包地址返回 404

管理员可在“系统配置 → 预览设置”配置内网镜像与安装策略。认证与网络白名单请按[生产部署第 7 章](deploy/production/README.md)配置。Vue 2、Vue 3 和 React JSX/TSX 均在服务端独立副本中准备预览。详见[预览实现说明](docs/component-preview.md)。

若重新解析后仍返回 404，说明不能仅靠应用侧重试解决。内网管理员需使用**与服务相同的 registry、账号和 scope 配置**核对包版本元数据及 tarball 是否可下载。例如截图中的 `babel-runtime@6.26.0`：

```bash
npm view babel-runtime@6.26.0 dist.tarball --registry=http://你的内网源/
```

若元数据不存在，需同步该包/版本或检查权限；若元数据存在但返回的 tarball URL 仍 404，需修复 Artifactory/Nexus 的虚拟仓库、代理缓存或压缩包内容。不要把元数据查询成功当作安装成功，也不要在应用里替换成另一个不兼容版本。修复并部署后必须重新解析并保存组件，刷新 iframe 不会补齐数据库里旧预览包的依赖。

浏览器现在会对缺失运行模块、缺失关联源码和不支持的源码类型明确报错，避免默认导出代理掩盖具名导入，继而出现 `undefined.name` 等二次异常。对于已经构建成功的 CommonJS/UMD UI 包，后端会同时保留原始模块命名空间，前端按需加载并从实际导出对象补齐具名导出，保留 callable default 与显式 ESM 导出优先级；兼容 `module.exports = { Button }` 和 Babel 的“默认安装插件 + 具名组件”形式，不创建不存在的组件。旧产物丢失了命名空间时必须重新解析生成。动态预览/示例的错误携带阶段和入口文件；Vue 自身抛出的数据初始化/渲染错误保留原始消息，不会强行补造 Props、路由或业务数据。

兼容模式按各工程选择包管理器，仅移除隔离副本里的旧锁与包管理器配置，按清单重新解析，实际版本可能与原仓库不同。独立 npm 项目默认按需安装，旧项目缺少间接依赖时可切换完整安装。

框架配置类和未选择环境的公共默认仍保留 `strict-lockfile=true`；需要可复现构建时可显式设回 true。无论哪种策略，均不删除源仓库锁文件、不使用 `--force`、不启用生命周期脚本、不自动更换包管理器；非冻结模式不是生产源码修复，也不能解决私有源缺包、认证、版本不兼容、Vuex/路由/业务接口等问题。

安装缓存签名包含命令、源配置、受控 npm 配置、workspace 子包清单和锁文件；无锁文件安装创建锁文件后记录安装后的状态。失败、中断不写成功标记。同一轮组件解析的样式编译和 JS 打包共享每个安装目录的结果（成功或失败），避免失败后重复安装并回传两份日志；失败默认缓存 3 分钟，可在预览设置中清除后重新解析。安装与每个依赖打包保留最新脱敏诊断日志，目录为 `log-directory/{安装目录哈希}/`；预览提示优先提取致命 npm/Yarn 错误，Node 弃用警告及 `node-sass` 警告保留在完整日志，不再挤掉真正原因。每份标准输出/错误最多保存 8MB，超限明确标记；同一目录/阶段覆盖最新日志，归档失败保留临时目录。

Yarn 1 报 `Your lockfile needs to be updated, but yarn was run with --frozen-lockfile` 时，配置私有源不会取消严格锁文件校验；该错误也不能证明一定是网络或 node-sass 原生绑定失败。请在内网**源仓库所选分支、所属 package/workspace 根目录**用仓库规定的 Node/Yarn 版本操作，不在 ComponentHub 的扫描缓存目录修锁：

```bash
node --version
yarn --version
git status --short
yarn install --ignore-scripts
git diff -- package.json yarn.lock
yarn install --frozen-lockfile --ignore-scripts
```

上述流程只适用于选择 `strict-lockfile: true` 的可复现部署：第一次安装用于维护源仓库锁文件，第二次是冻结安装验收。检查 diff 后由仓库维护者提交锁文件及必要的清单修改，重新扫描该分支并保存组件。兼容模式不要求为了预览先修源仓库锁文件。若源仓库安装成功、仅扫描缓存失败，再核对扫描分支/提交、包管理器版本、清单和锁文件是否有缓存修改以及仓库级 registry 配置。缓存同步仍检查已跟踪文件的未提交修改/冲突，并检查 Git pull 结果；脏缓存或拉取失败时停止扫描，不自动覆盖修改、不把同步失败的旧缓存当作最新源码使用。

更新配置或部署后必须重新解析并保存组件预览包，数据库中的旧预览不会自动补齐依赖。此改造针对依赖安装/打包，不把 Vue 2 库自动变成 Vue 3 库；Vue 2、应用级路由/状态、接口请求仍有单独的运行时适配边界。

### 7.5.1 Sass / Less 样式预编译

`SFC style ... Cannot read properties of undefined (reading 'renderSync')` 是浏览器 SFC 编译器找不到 Sass，而不是私有 npm 源鉴权失败。`<style lang="scss">` / `lang="sass"` 会调用 Sass 的 Node API；后端装好依赖或配置 `registry` 不会把 Sass 注入浏览器。预览现在会在服务端先生成 CSS，并移除已编译 style 块的 `lang/src`，保留 `scoped/module` 供对应 Vue 编译器处理。独立导入的 SCSS/Sass/Less 文件会加 CSS 标记，避免浏览器再次预处理。

建议在低权限构建环境部署受控工具链，不依赖 Vue 2 工程中的旧 `node-sass` 原生绑定。把本仓库 `config/preview-style-tools` 中的 `package.json` 和锁文件复制到 `/opt/preview-style-tools`，按内网实际认证要求准备受控 npm 配置，在该目录执行：

```bash
npm ci --replace-registry-host=always --include=optional --ignore-scripts --no-audit --no-fund --registry=http://你的内网源/repository/npm-group/
```

工具链锁文件不绑定开发者的外网镜像地址，由部署 registry 解析锁定版本。内网源须同步所锁定的 Dart Sass、Less、SFC 解析器及其依赖；认证通过受控 npm 配置提供，勿写入仓库。

```yaml
component-hub:
  preview:
    bundle:
      node-executable: /usr/bin/node
      style-tool-directory: /opt/preview-style-tools
      # 仅在仓库构建原本注入了全局 Sass 变量时按实际配置：
      # style-additional-data:
      #   scss: '@use "@/styles/variables" as *;'
```

`style-tool-directory` 留空时解析入口所属 package/workspace 中的编译器；指定受控目录后优先使用该工具链。仅有样式预处理、没有第三方 JS import 的组件也会走依赖安装和样式编译。支持 Sass 局部文件、`@use/@forward/@import`、仓库别名、`~@scope/package/...`、Less 导入以及外部 `<style src>`。仓库链接/路径不能越界，Less inline JS 和 `@plugin` 被禁止，不执行仓库 webpack/vite 配置；该路径检查不替代操作系统隔离。

webpack `additionalData`/`sass-resources-loader` 注入的变量或 mixin 无法仅从 SFC 猜出，需显式配置 `style-additional-data`。CSS Modules、运行时主题和资产仍受原沙箱能力限制；Stylus、自定义预处理器/可执行插件暂不支持。编译器缺失、变量未定义、导入文件缺失或超时都会在 `${log-directory}/{仓库目录哈希}/styles.log` 留下具体原因，并在预览范围提示中展示。旧包/失败块只跳过未编译样式，保留模板和组件交互，不再让样式导致 `renderSync` 整体报错；不能把降级预览当作视觉完整验收。

部署前后端和上述工具链后，重新扫描/解析并保存组件，旧数据库预览包不会自动生成 CSS。仅更新前端也能让旧包避开该异常，但预处理样式会明确降级。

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

local / prod 的模型白名单统一放在 `component-hub.ai.models`。`spring.ai.models` 不是本项目读取的配置，不能覆盖默认白名单。两个 profile 均显式声明列表，prod 覆盖默认列表而不是与其合并：

```yaml
component-hub:
  ai:
    models:
      - code: Qwen3.6-27B-ascend
        name: Qwen3.6-27B-ascend
        enabled: true
      - code: deepseek-v4-flash
        name: deepseek-v4-flash
        enabled: true
```

生产默认模型为列表中的第一个 `Qwen3.6-27B-ascend`，`spring.ai.openai.chat.options.model` 同步设为该值；它仍位于 Spring AI 的客户端参数下，不能把整个 `spring.ai` 搬到 `component-hub.ai`。Qwen 的大小写和模型 ID 原样发送，公司网关地址、API Key 和密钥池保持各环境配置。`deepseek-v4-flash` 沿用 DeepSeek V4 的关闭思考模式参数；Qwen 不携带 DeepSeek 专属参数。模型选项由后端接口下发，无需修改前端硬编码。

本机 `application*.yml` 被 Git 忽略，勿为提交模型改动而强行纳入包含凭据的配置。可交付的无密钥覆盖模板为 `config/ai-models-prod.example.yml`，可随 `--spring.config.additional-location=file:/etc/component-hub/ai-models-prod.yml` 加载。部署时启用 `prod` profile 并同步外部配置；旧外部配置、命令行或环境变量若使用同名 Spring 属性仍可能覆盖新值。自定义 `COMPONENT_HUB_AI_MODEL` 等变量不会在没有 YAML 占位符映射时自动生效。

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

说明现有数据库的草稿字段约束与当前结构不一致。对照 `db/oracle/ddl.sql` 在单独维护窗口调整对应列的可空约束；全量建表脚本只用于空库，不要直接在已有正式库中执行。

### 保存草稿出现 `CK_COMPONENT_TYPE`

数据库只接受 `BASE` 或 `BUSINESS`。当前代码会归一化 AI 结果并在保存前校验；确认后端已重启并加载最新代码。

### AI 返回 `RULE_FALLBACK`

依次检查模型 Key、Base URL、网络、模型名、超时和结构化 JSON。规则兜底结果仍可带入录入页，但必须人工检查。

### SSE 没有实时进度

确认代理关闭缓冲、读取超时大于 180 秒，并允许 `text/event-stream` 长连接。前端仍可使用任务状态轮询兜底。

### 仓库连接检测失败

检查仓库 URL、网络、分支和非交互凭据。生产环境默认禁止 `file://`；本地仓库仅用于开发验收。

### Vue 2 仓库预览

仓库解析按入口所属 `package.json` 的 `vue` 依赖识别 Vue 2 / Vue 3；子包优先于 workspace 根声明。版本元数据存入预览包的 `__preview_runtime__.json`，随现有 `filesJson` 保存，无需升级数据库表。无明确声明的旧记录仍默认 Vue 3；跨主版本范围或未知版本无法解析时会明确提示，不静默猜测。

Vue 2 使用独立 iframe 中的 Vue 2.7.16 和 Vue 2 SFC 编译器，兼容常见 Vue 2.6 Options API、`Vue.extend`、`value/input`、自定义 `model`、`.sync` 和作用域插槽；主站继续使用 Vue 3。预置 Element UI 2.15.14（含样式、图标字体以及 `element-ui/lib/button` 等组件导入），Vue 3 仍使用 Element Plus。其他企业依赖继续由服务端安装和打包，不自动执行仓库 main.js 或接入真实路由、Vuex、接口与登录态。依赖这些业务上下文的组件仍需提供独立示例或预览适配层；Vue 2 JSX、class 装饰器、自定义 webpack loader 不在支持范围。Sass/Less 预处理样式按 7.5.1 节在服务端编译。

前端 `npm run dev/build/test` 会从锁定依赖同步 `public/preview-vendor`，服务器只需发布完整 `dist`，无需公网 CDN。Element UI 仅以浏览器 UMD 资源加载在 Vue 2 iframe 内，不能在主站 Vue 3 中 import/use；其 npm peer override 只用于避免离线运行资源与主站 Vue 版本的安装冲突。Vue 2 已停止官方维护，本功能是旧仓库兼容，不建议新项目采用 Vue 2。

部署新的后端 JAR 和前端 dist 后，**重新解析并保存旧 Vue 2 组件**，才能生成版本元数据；只刷新浏览器不会改变数据库中旧预览包。

## 15. 按仓库选择运行环境与模型诊断

`component-hub.preview.runtime` 提供任务级 Node/包管理器选择和受控模型诊断。部署模板见 `config/preview-runtimes.example.yml`，完整内网准备步骤见 `deploy/production/README.md` 的“按仓库选择 Node 并调用模型诊断”。该功能默认关闭，准备已安装的多版本 Node 和包管理器 JS CLI 后启用。

运行前读取组件所属 package/workspace 的 `engines`、`packageManager`、最近的 `.nvmrc` / `.node-version`，实际探测工具版本，过滤不兼容环境。构建在独立源码快照中进行，依赖目录按仓库、源码摘要、Node/包管理器版本和平台隔离。每个工作区持有进程间文件锁，安装签名包含实际运行环境。一次成功的环境选择和依赖安装可供后续同源码、同要求的组件预览复用。

安装、样式编译和依赖打包共享不可变 `PreviewRuntimeContext`。仅在版本相关错误出现时，将版本要求、可用环境和脱敏错误摘录交给已有模型网关。模型可返回 `select_runtime` 或 `stop`，服务端校验候选 ID、仓库约束、重复尝试和最多两次调整限制。详细日志为 `runtime-inventory.log`、`runtime-attempt-N.log`、`runtime-decision-N.log`，预览包内 `__preview_build__.json` 记录实际版本和结果。模型调用失败保留原构建错误。

当前实现复用后端任务执行器及子进程，通过工作区和进程环境区分任务，操作系统隔离继续由专用低权限容器或部署环境提供。源码软链接和超过快照容量限制的仓库会明确报错。普通组件的浏览器 Vue 2 / Vue 3 预览链路继续使用现有运行时，本文功能处理服务端构建环境适配。

## 16. 后续演进建议

- 引入 Flyway 或 Liquibase，把手工 SQL 升级改为可追踪的自动迁移。
- 为组件聚合保存、部门数据权限、发布校验和 Oracle 集成补充数据库测试。
- 为私有 Git 仓库实现可审计的凭据提供器，避免依赖运行机器的隐式凭据。
- 对仓库缓存和临时 AI 文件增加定时清理、磁盘配额和监控。
- 根据实际负载拆分前端静态资源和后端 API；只有当业务确实需要独立发布或扩容时，再考虑拆分 Maven 模块或微服务。
