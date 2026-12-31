# 组件预览实现说明

任务持久化领取、刷新恢复、失联重试、预览故障后的代码入口和 Linux 隔离包装器见 [任务恢复与上线验收](reliability.md)。

预览使用真实组件源码。后端在独立副本里安装依赖并编译样式。Vue 入口按主版本选用浏览器运行时，可额外生成演示 SFC。React 入口由服务端打包，浏览器在隔离 iframe 内挂载。构建失败时保留诊断信息，安装及调整都不写入源仓库。

## 1. 完整处理流程

```mermaid
flowchart TD
    A[仓库解析或自动扫描] --> B[定位组件与关联源码]
    B --> C[模型生成文档草稿或规则解析]
    C --> D[组装真实组件源码包]
    D --> W[创建隔离副本并应用内网镜像策略]
    W --> E{启用运行环境协调}
    E -->|开启| F[源码快照与已安装环境筛选]
    E -->|关闭| G[使用服务已有构建环境]
    F --> R[选择运行环境]
    R --> H[识别框架与入口]
    G --> H
    H --> I[按需安装依赖并预编译样式]
    I --> J[打包 Vue 依赖或 React 组件及样式]
    J --> K{满足模型诊断条件}
    K -->|模型选择其他环境| R
    K -->|React| L
    K -->|Vue| Q[模型生成引用真实组件的演示 SFC]
    Q --> S[结构与编译校验：成功加入演示，失败保留原入口]
    S --> L[预览包与警告写入解析结果]
    L --> M[保存组件时持久化预览包]
    M --> N[浏览器 iframe 选择运行时]
    N --> O[挂载 Vue 或 React 组件]
    O --> P[参数更新、事件回传和错误展示]
```

图中模型诊断分支只在运行环境协调开启、出现版本相关错误、有未尝试的兼容环境且允许继续调整时执行。每次调整沿用本任务捕获的源码快照，重新执行对应环境下的服务端处理。

| 入口 | 预览数据来源与处理 |
| --- | --- |
| AI 仓库解析 | 上传组件用于定位仓库入口，读取仓库中真实源码和关联文件，再生成文档与预览包 |
| 自动扫描生成草稿 | 使用同一套源码组装、依赖构建和预览处理逻辑 |
| AI 单文件解析 | 在临时目录写入上传入口，无法自动补齐其他本地文件。React 缺少版本声明时，兼容模式按需安装默认使用 ^18.3.1 |
| 已保存组件的动态预览 | 读取组件已保存的预览包，在浏览器中运行 |
| 文档中的 Vue 示例 | 使用示例模板，并按需复用组件预览包中的组件和依赖 |

AI 解析完成表示已有结构化草稿和解析结果。依赖安装或预览构建错误可以作为警告随结果返回，页面挂载结果需要在打开预览后确认。

## 2. 源码收集与预览包

仓库入口通过依赖关系收集关联文件，包含可解析的相对引用、目录入口及仓库别名引用。别名配置用于查找仓库文件，部分项目构建约定仍需要显式配置。

`PreviewAssembler` 从已读取的真实源码组装 `ComponentPreview`。当前动态预览入口需要是源码包中的 .vue、.jsx 或 .tsx 文件。预览源码组装阶段最多收集 30 个文件，总源码内容上限为 1 MiB。

预览对象包含以下字段。

| 字段 | 内容 |
| --- | --- |
| `entryFile` | 真实组件入口路径，演示文件不会替换它 |
| `files` | 相对路径到文件内容的映射，包含源码、CSS、依赖产物和平台元数据 |
| `defaultSlot` | 默认插槽的预览内容 |
| `warnings` | 依赖缺失、构建失败、适配限制等提示 |

一份完成服务端处理的文件映射可能包含以下内容。

```text
src/components/ContactList.vue
src/utils/format.ts
src/styles/contact.scss              内容可能已转换为带标记的 CSS
__preview_vendor__/axios.mjs         服务端生成的第三方依赖产物
__preview_runtime__.json             浏览器 Vue 主版本识别结果
__preview_build__.json               启用环境协调后的构建尝试记录
.component-hub-preview/<摘要>.vue     模型生成的演示文件，import 真实组件
__preview_demo__.json                演示入口、对应真实组件及说明
```

`__preview_runtime__.json` 保存 `vueMajor` 和仓库中的 Vue 版本声明。`__preview_build__.json` 在环境协调完成构建尝试后保存各次 profile、实际 Node/包管理器版本、平台、错误信号和状态。其 `BUILT` 状态表示服务端处理未报告构建错误，浏览器挂载会单独产生运行结果。

### 2.1 模型生成单文件演示

Vue 入口的手动仓库解析和自动扫描均在依赖、样式及运行环境重试完成后调用 `PreviewDemoService`，每个组件本轮最多生成一次。模型使用现有网关和默认模型，也可通过 `demo.model` 指定已配置的模型。演示生成客户端不带仓库工具；请求只提供有界的真实源码上下文、入口、Vue 主版本和依赖声明，不提供 npm 认证或后端密钥。

模型返回 `source` 与 `description` JSON。SFC 使用普通 JS Options API，默认导入真实组件为 `PreviewTarget`，提供示例参数、插槽、事件与必要的模拟函数。Vue 2 使用 2.6+ 模板语法，Vue 3 使用对应版本语法。上传组件若支持替换请求函数，则传入本地模拟上传回调；不支持替换时只提供静态或禁用提交的演示，不能使真实后端请求在沙箱中工作。

服务端通过受控 `@vue/compiler-sfc` 3.x 解析和编译校验，不执行生成的 JS。校验包含实际组件导入、注册与渲染、三项协议 Props、参数和事件透传、JS/模板语法、普通 CSS，以及新增依赖和不支持 API 的检查。校验是结构检查；浏览器挂载仍可能暴露业务上下文缺失等问题。校验工具优先使用 `bundle.style-tool-directory`，为空时从入口所属 package 查找。Vue 2 仓库建议始终配置受控工具目录，不要求源仓库升级编译器。

验证通过后，文件以源码和入口的 SHA-256 摘要命名，写入服务拉取的仓库缓存根目录 `.component-hub-preview/`，不改业务源码或仓库依赖清单，不自动提交。并发产生相同内容可复用；已存在的不同内容不覆盖。该目录从组件扫描、模型源码读取、依赖签名和运行环境源码快照中排除。生成的 SFC 与元数据同时加入预览包，页面运行不需要读服务器上的文件，不需要数据库表结构变更。包含演示后仍遵守最多 40 文件、4 MiB 的保存限制，单份演示源码上限 48 KiB。

`__preview_demo__.json` 约定如下。原始 `entryFile` 保持 `src/components/Upload.vue`。

```json
{
  "entryFile": ".component-hub-preview/<64位摘要>.vue",
  "componentEntry": "src/components/Upload.vue",
  "generatedBy": "MODEL",
  "description": "文件列表和模拟上传演示"
}
```

演示 SFC 声明 `previewProps`、`previewListeners`、`previewSlots`，分别接收用户覆盖的参数、真实组件事件监听器和字符串插槽。它以 `targetProps` 合并示例参数与用户覆盖，以 `targetListeners` 合并内部状态处理与宿主监听器，再交给真实组件。模型超时、非法输出、缺少编译工具、超出包限制或文件写入失败时，不加入演示元数据，返回原组件预览和明确警告。生成/校验失败不触发 Node 切换或重复安装依赖。

### 2.2 内网模型的调度、预算和重试

正式 `DeepSeekModelGateway` 的解析、演示生成和运行环境诊断共用 `ModelCallCoordinator`。默认并发为 1、模型等待队列为 32、排队最长 20 分钟。取得配额后才开始生成计时：解析和演示默认 10 分钟，运行环境诊断默认 3 分钟。等待配额不消耗生成预算；连接超时默认为 10 秒。排队、生成、重试、收到流式输出和上下文裁剪会发布任务进度，已有 SSE 心跳继续工作。

生成时限包含该次操作的工具调用和重试退避。取消或达到执行时限会中断工作线程并关闭活动响应；配额由工作线程实际退出时释放，防止尚未结束的客户端请求与下一次调用重叠。租约、队列和执行错误有独立分类，认证信息、完整源码和远端错误正文不写入模型调用日志。日志包含 call、phase、model、queueMs、executionMs、requests、inputBound、promptTokens、completionTokens 和 truncated；token 用量仅在模型返回 usage 时可得，缺失以 -1 表示。

当前网关不再使用外层 `component-hub.ai.task-timeout`、`demo.timeout` 或 `runtime.decision-timeout` 包住排队过程；这些旧限时仅保留给不管理调用生命周期的测试/替代网关。正式模型限时统一在 `component-hub.ai.execution` 配置，演示编译校验独立使用 `component-hub.preview.demo.validation-timeout`，默认 60 秒。旧的 30 秒配置不会再提前取消正式演示请求。

上下文窗口、最大输入、最大输出和安全余量按模型配置，默认分别为 100000、65000、8192、4096。使用 UTF-8 字节长度加消息开销作为 byte-BPE 模型的保守 token 上界估算，不把字符数当作 token 数，也不声称是 Qwen tokenizer 的精确计数。源码先按入口优先裁剪，HTTP 发送前再检查完整序列化请求（系统提示、工具定义、所有工具返回均计入）。超预算时先缩短旧工具结果，保留工具调用 ID 与响应配对，再裁剪源码上下文；不可裁剪的指令仍超限时明确拒绝发送。工具轮次、HTTP 响应大小和输出 token 同样受限。源码收集的字节上限与真实预览包保持原逻辑，不会修改源仓库文件。

Spring AI 默认的内部重试已关闭，由网关统一管理：默认最多 3 次尝试，仅对 408、429、5xx 和网络临时故障进行带抖动的指数退避，并遵守 Retry-After 和执行剩余时限。401/403/402 会冷却当前密钥，只有存在其他已配置可用密钥时才在总尝试上限内切换。参数错误、上下文超限、非法响应、输出达到上限、取消和执行超时不重复提交；业务层不再为这些失败叠加另一轮模型重试。

`models[].streaming=true` 可为演示生成、运行环境决策和没有仓库绑定的解析启用 OpenAI `/v1/chat/completions` SSE 接收；默认关闭，需先验证企业网关支持。包含仓库工具的源码解析继续使用同步工具调用链，使每轮工具历史都经过发送前预算校验。流式接收仍受相同的队列、总时限、响应大小及重试策略约束；未收到完成标记的断流不能作为成功结果。当前没有实现 Anthropic `/v1/messages` 协议转换。

不包含凭据的完整参数模板为 [model-execution.example.properties](../config/model-execution.example.properties)。模板列出完整生产模型白名单，因为 Spring 在不同配置源之间替换列表；不要仅覆盖某个列表下标的一个字段导致其他模型丢失。可将文件在内网改名后额外加载：

```bash
java -jar /opt/component-hub/app.jar --spring.profiles.active=prod --spring.config.additional-location=file:/etc/component-hub/,file:/etc/component-hub/model-execution.properties
```

#### 多实例共享配额

默认是单 JVM 限流。多个 Component Hub 实例共用低并发模型时，所有实例应连接同一个 Oracle schema，使用相同的 `execution.shared-scope`、`concurrency` 并设置 `execution.shared-limit=true`。它们通过 `AI_MODEL_LEASE` 竞争槽位：短事务获取、每 10 秒续约、60 秒到期，调用结束按 owner 释放；模型等待期间不占用数据库连接。数据库或续约失败时停止提交/取消当前调用。共享限流只协调采用这套配置的 Component Hub 实例，不限制 Claude Code 等外部客户端；远端在 HTTP 取消后是否立即停止推理仍取决于模型服务。

全新数据库的 `ddl.sql` 已包含租约表。已有正式库不用清库，先停止所有实例并等待原有调用结束，单独执行下面的建表语句，再统一启用共享配置后启动。不要让共享模式与旧的本地限流实例同时处理请求。

```sql
CREATE TABLE AI_MODEL_LEASE (
    SCOPE_KEY VARCHAR2(128) NOT NULL,
    SLOT_NO NUMBER(4) NOT NULL,
    OWNER_ID VARCHAR2(64) NOT NULL,
    EXPIRES_AT TIMESTAMP(6) NOT NULL,
    CONSTRAINT PK_AI_MODEL_LEASE PRIMARY KEY (SCOPE_KEY, SLOT_NO),
    CONSTRAINT CK_AI_MODEL_LEASE_SLOT CHECK (SLOT_NO BETWEEN 1 AND 16)
);
```

前端从安全配置接口读取 `maxWaitSeconds`，SSE 断开后的状态轮询按此窗口继续等待，不再固定约 3 分钟。心跳不会清空百分比或覆盖排队状态；取消或离开页面会结束当前进度连接，旧请求返回后不会覆盖新任务的页面状态。

## 3. Vue 2 与 Vue 3 的选择

后端先读取入口所属 package 的 `package.json`，依次检查 `dependencies`、`devDependencies`、`peerDependencies` 中的 `vue`。入口 package 缺少声明时，再检查所属 workspace 的安装根目录。必要时读取已安装的 Vue 版本辅助判断。

| 识别情况 | 浏览器行为 |
| --- | --- |
| `vueMajor=2` | 加载随前端发布的 Vue 2.7.16、Vue 2 SFC loader、Element UI 及样式 |
| `vueMajor=3` | 加载随前端发布的 Vue 3、Vue 3 SFC loader、Element Plus 及样式 |
| `vueMajor=0` 或元数据无法解析 | 明确提示无法确定 Vue 主版本，要求检查声明并重新解析 |
| 历史预览缺少版本元数据 | 动态预览沿用 Vue 3 默认行为；独立示例可根据 `framework` 中的 Vue 2 标记选择运行时 |

浏览器使用前端 `dist/preview-vendor/` 中发布的固定运行资源。仓库声明的 Vue 小版本用于识别和诊断，页面运行时版本取决于前端交付资源。例如 Vue 2.6 仓库的兼容预览使用 Vue 2.7.16。Vue 2 沙箱把 `@vue/composition-api` 的常用入口映射到同一 Vue 实例内置的 ref、computed、defineComponent、生命周期等 API。插件独有的扩展仍需单独验证。Vue 3 保留原有依赖解析逻辑。仓库中的 UI 库声明也需要与页面预置 UI 库的行为相容。

完整发布前端 `dist` 后，Vue、SFC loader 和预置 UI 库可在内网同源加载。

## 4. Node 与包管理器运行环境

### 4.1 关闭环境协调

`component-hub.preview.runtime.enabled` 的代码默认值为 `false`。此时服务端在现有仓库缓存中处理依赖，使用部署配置、包管理器命令和服务进程 PATH。样式编译的 Node 路径由 `bundle.node-executable` 指定。

### 4.2 开启环境协调

启用前需要准备好 Node 可执行文件和 npm/Yarn/pnpm 的 JS CLI 入口，并登记到 `runtime.profiles`。程序会实际探测工具版本，从配置列表中筛选满足仓库声明的环境。

识别规则包括以下内容。

- 组件所属 package 与安装根目录的 `engines.node`、对应包管理器的 `engines`。
- `packageManager` 声明，缺少时读取 `devEngines.packageManager`，并结合锁文件确定包管理器。
- 从组件所属 package 向仓库根查找最近目录的 `.nvmrc`、`.node-version`，同一目录中存在的两个声明都会参与校验。
- Node 版本文件采用单行版本或支持的稳定版本范围，`lts/*` 等别名需要在 profile 的 `aliases` 中显式登记。

包管理器选择支持 npm、Yarn、pnpm。仓库明确声明的管理器优先。严格模式拒绝冲突的锁文件，兼容模式以显式声明为准。

未声明管理器且存在多种锁文件时，严格模式要求仓库消除歧义。非严格模式只从已有锁文件对应的管理器中选择，依次参考pnpm 工作区、现代 Yarn 标记、唯一的 engines 管理器声明。仍无法区分时按 npm、pnpm、Yarn 顺序选择。旧 Vue 2 项目同时保留 package-lock.json 和 Yarn 1 锁文件且没有其他线索时会使用 npm。实际选择记录在服务日志中。

在符合要求的环境中，优先复用同源码、同要求下已成功的环境选择，再选择 `default-profile`，最后按配置顺序选择第一个可用环境。

### 4.3 工作区和缓存

自动扫描按仓库创建批次。遇到第一个可生成的入口时才捕获源码快照，后续入口复用它及仓库别名和分类清单，结束时释放快照。安装副本继续按项目路径、源码摘要、依赖集和配置区分。运行环境协调开启时仍可能对构建副本再次捕获快照。手工解析使用独立快照。

受信任的预览构建复制仓库源码到独立快照，并核对捕获前后的内容摘要。快照排除 VCS 元数据、原有 `node_modules` 和平台生成的 `.component-hub-preview`，保留 `dist`、`build` 等可能被本地 workspace 包引用的文件。

工作目录下的 builds 保存按项目、配置和安装需求隔离的副本，profiles 保存运行环境副本。依赖工作区由源仓库路径、源码内容摘要和运行环境指纹区分。指纹包含 profile、Node 路径及实际版本、包管理器入口及实际版本、平台架构。相同工作区在处理期间持有进程间文件锁，争用会返回可识别的错误。

安装、样式和依赖打包共享同一个 `PreviewRuntimeContext`。运行环境通过当前子进程的 Node 路径和 PATH 生效。成功的环境选择和依赖安装可以在后续解析中复用。

当前快照要求普通源码文件，单文件上限为 32 MiB，总内容上限为 512 MiB，文件和目录合计上限为 100000。源码软链接会明确报错。依赖安装后生成的 `node_modules` 链接另有仓库路径边界检查。

## 5. 统一内网源与依赖安装

管理员在“系统配置 → 预览设置”修改中央镜像、按需安装、旧版 npm 同级依赖兼容、Vue 打包数量和失败缓存时间。服务端也校验 ADMIN。首次使用 component-hub.preview.bundle.registry，保存后读取运行工作目录的 preview-settings.json，下一次构建生效。镜像留空时自动下载关闭。运维负责认证、工具路径、网络白名单和开启受信任环境，页面不能指定系统命令、密钥或变更受信任开关。

兼容模式在副本中移除旧锁文件与仓库的包管理器配置，保留管理器选择，按清单重新解析，实际版本可能不同。独立 npm 工程默认按需选择运行依赖，工作区、Yarn、pnpm 或有覆盖规则的项目使用完整清单。缺包时可关闭按需安装。严格模式保留锁文件并检查下载地址。

| 包管理器 | `strict-lockfile=true` | `strict-lockfile=false` |
| --- | --- | --- |
| npm | 有 npm 锁文件时使用 `ci`，无锁文件使用 `install` | `install --package-lock=false` |
| Yarn 1 | 有锁文件使用 `--frozen-lockfile` | `--pure-lockfile` |
| Yarn 2+ | 有锁文件使用 `--immutable` | 非冻结安装 |
| pnpm | 有锁文件使用 `--frozen-lockfile` | `--no-frozen-lockfile` |

公共默认采用严格策略，当前 local/prod 配置和交付的预览构建模板采用非严格策略。非严格安装会备份并恢复安装根目录的清单和锁文件，安装失败或中断也执行恢复。恢复失败时保留诊断目录并拒绝写入成功缓存标记。

安装器禁用依赖生命周期脚本，Yarn 2+ 使用环境变量禁用脚本并采用 `node-modules` linker。统一源认证、私有 scope、CA 和兼容设置通过受控 `npm-userconfig` 等配置提供；Yarn 2+ 的认证与 scope 需由运维在受控环境中准备。

同一轮解析中，样式和 JS 处理共享各安装目录的成功或失败结果。安装缓存签名包含安装命令、锁策略、registry、受控 npm 配置、workspace 清单与锁文件，环境协调模式还包含运行环境指纹。安装失败默认缓存 3 分钟，设置范围 0 到 30 分钟，0 表示关闭。签名变化或管理员清除失败缓存后可重新解析。验证镜像时需同时检查私有 scope、认证及实际压缩包是否齐全。详情参见生产部署文档第 7 章。

## 6. 样式与第三方 JS 处理

React 的 .jsx 和 .tsx 入口使用 esbuild 及项目的 React、ReactDOM，生成 __preview_react__.js 和 __preview_react__.css。优先使用默认导出，再按文件名或具名组件匹配。支持 CSS Modules、Sass、Less 和常见图片字体内嵌。运行时元数据标记为 react。React 不生成 Vue 演示文件。业务上下文、特殊构建插件和应用启动逻辑需单独适配。

Vue 的企业依赖打包时将配套 CSS 一起注入预览区域。样式编译先处理 SCSS、Sass、Less 和 `<style src>` 等输入，按需安装对应仓库依赖。编译器优先使用受控 `style-tool-directory`，留空时从所属 package/workspace 解析。全局变量、mixin 等项目注入约定可通过 `style-additional-data` 提供。

生成的 SFC 样式块保留 `scoped`、`module` 等属性，并转换为可交给浏览器处理的 CSS。独立预处理样式文件写入已编译标记。失败时保留提示，浏览器会跳过仍需 Node 预处理的样式块，组件逻辑可继续尝试运行。

第三方 JS 由 esbuild 按 npm 包名生成浏览器 ESM 产物，并写入 `__preview_vendor__/`。Vue、Element UI、Element Plus 由浏览器预置运行时提供。CommonJS/Babel 模块保留真实命名空间，前端加载时兼容默认导出和具名导出。

同一包的根入口及子路径合并为一份产物，沙箱按完整导入路径选择对应导出。默认最多处理 8 个不同的 npm 包，每个包最多 64 个入口，单包产物上限为 700 KiB，打包阶段总包上限默认 4 MiB。组件保存层还会独立校验最多 40 个文件和 4 MiB 总内容，包含路径、元数据和依赖产物。

**旧组件如何恢复预览**

先更新后端和前端。已保存的预览包不会随部署自动重建。未发布且未经人工修改的自动草稿可以在「自动扫描」开启覆盖并手动重扫，其他组件请在编辑流程中重新解析、核对并保存。页面的「重新载入」只会再次加载已有预览包。若仍报错，先看该仓库的 install.log，再看对应的依赖打包和样式编译日志。

## 7. 模型自动调整的触发条件

文档生成模型与运行环境诊断各有职责。前者生成组件说明、属性、事件和示例等结构化草稿；后者只处理本轮服务端构建中的运行环境问题。诊断使用 `runtime.model`，留空时采用模型网关默认模型。

以下条件同时满足时，协调器才会调用诊断模型。

1. 环境协调已启用，`ai-recovery=true`，模型网关可用。
2. 错误包含引擎版本、原生模块 ABI、OpenSSL、语法版本或包管理器选项相关信号。
3. 存在满足显式仓库约束且本任务尚未尝试的 profile。
4. 本任务剩余的环境调整次数大于零。

模型接收版本要求、当前环境、候选环境和脱敏错误摘录，返回受限 JSON 决策。协调器校验后执行 `select_runtime` 或 `stop`。仓库检查、依赖安装和打包由服务端程序编排。

调整次数默认和上限均为两次，因此最多尝试三套环境。正式网关的单次模型决策默认限时 3 分钟（取得模型配额后计时），使用 `component-hub.ai.execution.runtime-timeout` 配置。重复选择、未知 profile、额外工具参数、无效 JSON、模型故障或超时都会结束该轮调整并保留原构建错误。诊断客户端与源码读取工具分开创建。

认证、依赖 404、网络、证书、权限和锁文件错误进入对应诊断流程。各安装命令和编译命令还有各自的超时。AI 文档生成的超时、模型诊断超时与依赖安装超时分别生效，部署时需一并评估整体耗时。

## 8. 保存与浏览器运行

仓库解析先将预览包随草稿写入 AI 解析结果。用户保存组件后，`ComponentPreviewService` 将入口、`files` JSON、默认插槽和警告写入 `COMPONENT_PREVIEW`。自动草稿生成也使用相同预览处理链路，并随其保存流程落库。

页面读取预览对象后创建 `sandbox="allow-scripts"` 的 iframe，React 执行打包脚本并注入配套样式。Vue 加载同源预览运行资源，通过 SFC loader 编译入口和关联源码。CSS 注入 iframe，外部 JS import 解析到预置模块或 `__preview_vendor__` 产物。

动态预览通过 `postMessage` 传递 Props、Slots 和事件配置，接收挂载结果、错误、尺寸和交互事件。源码包在首次加载或强制重新加载时下发，通常调整参数时复用已加载组件。Vue 2 的 `value/input`、自定义 `model` 和 Vue 3 的更新事件分别适配。

存在有效演示元数据时，动态预览加载真实组件以读取事件/model 约定，并挂载生成的演示 SFC。初始参数面板的空数组、空对象等不覆盖示例数据，只有修改过的参数与插槽才作为覆盖值发送；“恢复默认参数”清除这些覆盖，重新使用示例值。“代码”页展示生成的完整 SFC。事件日志继续接收真实组件的事件。历史记录、无效元数据或未生成演示时继续挂载原组件；文档静态示例始终引用原组件入口。

示例预览加载示例模板，并在可用时将组件本体注册到示例应用中。非 Vue 示例及无法规范化为模板的内容展示源码或适配说明。

iframe 的 CSP 配置包含 `connect-src 'none'`，运行环境适合独立组件演示和示例数据。真实接口请求、父页面登录态、应用级路由及状态需要额外的业务上下文适配。

## 9. 配置与诊断入口

以下默认值来自配置类，环境配置可以覆盖。

| 配置项 | 代码默认值 | 作用 |
| --- | --- | --- |
| `bundle.enabled` | `true` | 服务端样式与第三方依赖处理总开关 |
| `bundle.trusted-build-environment` | `false` | 允许运行构建子进程的部署确认 |
| `bundle.registry` | 空 | 中央 npm 源地址 |
| `bundle.strict-lockfile` | `true` | 锁文件安装策略 |
| `bundle.install-dependencies` | `true` | 按需自动安装 |
| `bundle.install-timeout` | `10m` | 每次依赖安装超时 |
| `bundle.timeout` | `60s` | 样式或单个依赖打包超时 |
| `bundle.log-directory` | `logs/preview-build` | 构建日志目录 |
| `runtime.enabled` | `false` | 任务级运行环境协调开关 |
| `runtime.ai-recovery` | `true` | 允许调用模型诊断 |
| `runtime.max-adjustments` | `2` | 自动调整次数，实际限制在 0～2 |
| `runtime.decision-timeout` | `30s` | 非托管替代网关的兼容限时，正式网关由 `ai.execution.runtime-timeout` 管理 |
| `runtime.work-directory` | `data/preview-runtime` | 源码快照、运行环境工作区和成功选择缓存 |
| `demo.enabled` | `true` | 仓库解析时生成演示 SFC，需受信任构建环境及可用编译工具 |
| `demo.model` | 空 | 留空使用网关默认模型，或指定现有模型编码 |
| `demo.timeout` | `30s` | 非托管替代网关的兼容生成限时，正式网关使用 `ai.execution.generation-timeout` |
| `demo.validation-timeout` | `60s` | 独立的演示编译校验时限，上限 5 分钟 |

表中配置项前缀均为 `component-hub.preview.`。生产日志通常配置为 `/home/logs/component-hub/preview-build`，生产运行环境工作区示例为 `/var/lib/component-hub/preview-runtime`。

| 日志或元数据 | 查看内容 |
| --- | --- |
| `runtime-inventory.log` | 仓库版本要求、可用及被排除的运行环境 |
| `runtime-attempt-N.log` | 各次构建的 profile、状态与错误提示 |
| `runtime-decision-N.log` | 模型选择、停止或决策失败 |
| `install.log` | 最近一次依赖安装输出及异常 |
| `install-original.log` | Yarn 旧 tarball 404 重试前的输出 |
| `styles.log` | 服务端样式编译错误 |
| `bundle-*.log` | 第三方依赖打包错误 |
| `demo-generation.log` | 演示生成状态、入口或失败摘要，不记录完整生成源码 |
| `demo-validation.log` | 演示结构/编译校验结果或文件写入失败摘要 |
| `__preview_build__.json` | 保存到预览包中的实际版本与尝试记录 |
| `__preview_demo__.json` | 演示 SFC 入口与真实组件的对应关系 |

日志按阶段实际使用的源仓库或构建目录摘要分组。提示中的安装/构建日志路径可用于定位对应工作区。同一目录、同一阶段保留最新记录。浏览器错误另外显示编译、初始化、挂载或更新阶段及入口文件。

## 10. 当前适配范围与维护操作

| 场景 | 当前处理与边界 |
| --- | --- |
| Vue 2 / Vue 3 常规 SFC | 按主版本选择前端预置运行时，支持常见模板、脚本和组件交互 |
| 仓库依赖版本不同 | 按所属 package/workspace 安装并解析；预置 Vue/UI 库仍受前端交付版本约束 |
| 多个 package 引用同一依赖 | 解析到同一真实安装位置时可共享；解析位置或安装根冲突时给出拆分预览提示 |
| 第三方 CommonJS 库 | 通过服务端 esbuild 转换并保留真实导出 |
| React JSX、TSX | 服务端编译后挂载。Vue SFC 内混用 JSX、TSX、CJS 源码仍受 Vue 加载器限制 |
| Sass / Less | 服务端预编译，失败时报告样式降级 |
| 图片、字体、`?url` 等资源 | 受模块解析器和 CSP 限制，部分请求按空值或占位降级 |
| 独立组件的示例参数、插槽、上传回调 | 模型生成演示 SFC，使用真实组件及本地示例数据/模拟请求 |
| Router、Vuex、Pinia、全局插件和业务接口 | 复杂应用上下文仍需仓库专用适配，不能保证任意组件自动运行 |
| 仓库 Vite/webpack 配置和自定义 loader | 当前处理使用受控工具与显式参数，项目中的可执行构建配置需要另行适配 |

构建任务由现有 Java 后端任务执行器启动子进程。工作区和进程环境提供任务间的文件及版本区分，操作系统权限、容器和网络隔离由部署环境提供。`trusted-build-environment` 应在部署条件落实后开启。

全量服务端 SFC 构建、按仓库精确打包 Vue/UI 运行时、发布独立 `index.html` 静态预览目录，以及仓库级 `component-hub.preview.json` / `setup.ts` 自动加载，属于后续演进方向。当前页面运行流程以本说明第 8 节为准。

| 操作 | 更新范围 |
| --- | --- |
| 调整页面参数 | 更新当前已加载组件的运行状态 |
| 点击“重新载入”或刷新页面 | 使用已有预览包重新编译、挂载 |
| 重新解析仓库组件 | 根据当前源码与配置重新准备环境和生成预览结果 |
| 将新的解析结果保存到组件 | 更新数据库中供页面读取的预览包 |
| 部署新的前端 dist | 更新浏览器 Vue/UI/SFC loader 运行资源 |

修改 registry、Node profile、样式工具链、依赖构建逻辑或仓库源码后，需要重新解析并保存组件，才能让页面使用新的依赖产物、CSS 和元数据。问题定位可依次检查运行环境清单、安装日志、样式/打包日志、保存的预览包，再查看 iframe 的运行错误。

## 11. 相关文档与代码

- 生产准备、配置合并和启用步骤。[内网生产部署](../deploy/production/README.md)
- Node 与包管理器的已安装路径示例。[运行环境配置模板](../config/preview-runtimes.example.yml)
- registry、esbuild 和样式工具配置。[预览构建配置模板](../config/preview-build.example.yml)
- 源码组装与工作区识别。[PreviewAssembler](../src/main/java/com/company/componenthub/ai/application/PreviewAssembler.java)、[PreviewRepositoryLayout](../src/main/java/com/company/componenthub/ai/application/PreviewRepositoryLayout.java)
- 隔离构建和管理入口可查阅 [PreviewSandbox](../src/main/java/com/company/componenthub/ai/application/PreviewSandbox.java)、[PreviewBuildSettings](../src/main/java/com/company/componenthub/ai/application/PreviewBuildSettings.java) 和 [预览设置页面](../../component-hub-web/src/views/admin/PreviewSettingsView.vue)。
- React 预览可查阅 [ReactPreviewCompiler](../src/main/java/com/company/componenthub/ai/application/ReactPreviewCompiler.java)、[打包脚本](../src/main/resources/preview/react-compiler.cjs) 和 [React iframe](../../component-hub-web/src/components/reactPreviewFrame.ts)。
- 环境选择与模型诊断。[PreviewRuntimeCoordinator](../src/main/java/com/company/componenthub/ai/application/PreviewRuntimeCoordinator.java)
- 演示 SFC 生成与编译校验。[PreviewDemoService](../src/main/java/com/company/componenthub/ai/application/PreviewDemoService.java)、[演示提示词](../src/main/resources/prompt/preview-demo.txt)、[校验脚本](../src/main/resources/preview/demo-validator.cjs)
- 依赖安装、样式和 JS 构建。[PreviewDependencyInstaller](../src/main/java/com/company/componenthub/ai/application/PreviewDependencyInstaller.java)、[PreviewStyleCompiler](../src/main/java/com/company/componenthub/ai/application/PreviewStyleCompiler.java)、[PreviewVendorBundler](../src/main/java/com/company/componenthub/ai/application/PreviewVendorBundler.java)
- 预览对象的校验与保存。[ComponentPreviewService](../src/main/java/com/company/componenthub/component/application/ComponentPreviewService.java)
- 浏览器版本适配、模块解析和交互。[previewRuntime](../../component-hub-web/src/components/previewRuntime.ts)、[previewModuleResolver](../../component-hub-web/src/components/previewModuleResolver.ts)、[DynamicComponentPreview](../../component-hub-web/src/components/DynamicComponentPreview.vue)、[ExampleStaticPreview](../../component-hub-web/src/components/ExampleStaticPreview.vue)
