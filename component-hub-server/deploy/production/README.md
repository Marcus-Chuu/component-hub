# Component Hub 内网生产部署

本流程面向 Linux、Oracle、Nginx 和 systemd。前后端由交付人员提前打包，再复制到内网。首次切换时清空全部测试业务数据、旧账号及基础配置，随后初始化正式管理员。

**本次隔离预览升级不新增数据库脚本。** 已上线的环境请保留现有数据，按第 7 章更新工具和配置，并同步更新后端 JAR、前端 dist。若跨版本升级，先核对下方历史升级要求。JAR 可能内含本机构建时的环境配置，请在受控环境核对后交付，避免外发。

组件预览的完整实现流程、运行环境与 Vue 和 React 入口选择、保存机制及适配范围见 [组件预览实现说明](../../docs/component-preview.md)。

已有环境部署本次任务恢复和改密版本前，停止全部 Hub 实例，执行本目录的 `prepare-reliability.sql`，再同时更新 JAR 和 dist。新建环境的 `ddl.sql` 已含这些字段，此步骤保留业务数据。升级行为、可选 Linux 沙箱和验收见 [任务恢复与上线验收](../../docs/reliability.md)。

管理员用户管理入口为 `/admin/users`，操作说明见 [管理员用户管理](../../docs/user-management.md)。本次功能复用已有表结构，无新增 DDL；升级后所有旧登录凭证失效，用户需重新登录一次。账号注销使用逻辑删除，不会清理组件和历史业务记录。

请在内网副本中填写正式管理员及部门资料。账号拥有 ADMIN 角色，首次登录需要修改密码。

### 已有生产库升级自动扫描

1. 备份数据库，停止全部后端实例。若尚未完成上面的任务恢复版本升级，先执行 `prepare-reliability.sql`。
2. 使用应用表所属账号，在本目录通过 SQL*Plus 或 SQLcl 执行 `@prepare-auto-scan.sql`。脚本为设置表添加覆盖策略，允许扫描日志记录无新提交的 `SKIPPED` 状态。DDL 会隐式提交，可重复执行。确认两个新约束均为 `ENABLED`，旧两值约束已移除。
3. 更新后端 JAR 和前端 dist，再启动服务。进入「系统配置 → 自动扫描」核对仓库数量及覆盖开关。原库未保存策略时沿用部署配置，默认跳过已有组件。扫描系统用户 ID 应与人工账号分开。
4. 保留业务数据升级时跳过下文清库、重建、初始化及磁盘清理步骤。全新库使用最新版 `ddl.sql` 和 `dml_prod.sql` 即可。

## 1. 交付内容

| 交付项 | 源工程位置 | 服务器位置 |
| --- | --- | --- |
| 后端 JAR | `component-hub-server/target/component-hub-server-0.1.0-SNAPSHOT.jar` | `/opt/component-hub/app.jar` |
| 前端完整 dist | `component-hub-web/dist/` | `/var/www/component-hub/` |
| 本文档及同目录文件 | `component-hub-server/deploy/production/` | `/opt/component-hub/deploy/` |
| 清理、完整建表及生产初始化 SQL | `component-hub-server/db/oracle/`（排除 `dml_test.sql`） | `/opt/component-hub/db/oracle/` |
| 样式工具清单及锁文件 | `component-hub-server/config/preview-style-tools/` | `/opt/preview-style-tools/` |
| 多运行环境配置模板 | `component-hub-server/config/preview-runtimes.example.yml` | 合并到 `/etc/component-hub/application-prod.yml` |

内网交付范围见 [目录与交付清单](../../docs/file-layout.md)。完成构建后可运行同目录 `New-IntranetDelivery.ps1`，按白名单复制交付文件到独立目录。

前端需完整复制 `dist`，包含 `assets`、`preview-vendor` 和字体文件。JAR 中应包含 Oracle JDBC 与 `orai18n`，当前 Maven 配置已声明这两项依赖。

如需在内网从后端源码重新打包，可在 `component-hub-server` 下执行 `mvn clean package`。外置 `test-data/` 和前端开发依赖不属于生产交付项，依赖这些资料的可选验收测试在前置条件不足时会明确跳过；其他单元测试正常执行。若旧版测试因缺少示例仓库或本机 Vue 编译器阻止打包，应同步 `WorkbenchRepositoryAcceptanceTest` 和 `PreviewDemoServiceTest` 的前置检查修复，无需补拷测试业务数据。

服务器准备 JDK 21、Nginx、SQL*Plus 或兼容 SQLcl 客户端。动态预览还需要 Linux 对应架构的 Node.js、npm，以及仓库实际使用的 Yarn/pnpm。服务账号应能访问 Oracle、模型网关、企业 Git 和私有 npm 源。包管理器及其所需版本应提前准备，避免首次预览时在线下载包管理器。

## 2. 停机与备份

这是首次从测试数据切换正式数据的流程。执行数据脚本前，关闭页面入口并停止连接同一数据库的全部后端实例，包括其他服务器和开发机实例。

```bash
sudo systemctl stop component-hub
```

由 DBA 完成 `COMPONENT_HUB` schema 的 Data Pump 导出或等效可恢复备份，并记录恢复方法。同步备份实际配置的上传目录、仓库缓存和外部配置。备份应覆盖正式操作前的同一停机时间点。

数据库入口统一放在 `component-hub-server/db/oracle/`，不再在部署目录维护另一套清理和账号 SQL。

| 脚本 | 执行效果 |
| --- | --- |
| `rollback.sql` | 删除全部 28 张应用表和数据、26 个序列；触发器、索引和约束随表删除 |
| `ddl.sql` | 创建全部表、序列、触发器、索引、约束和注释，不插入数据 |
| `dml_prod.sql` | 写入正式部门、三个角色、管理员及停用的自动扫描配置；成功后自动提交 |
| `dml_test.sql` | 仅供独立测试库使用，不进入生产交付白名单，不在生产执行 |
| `clear.sql` | 只删除自动扫描标记且从未发布的草稿及其关联数据，保留其他数据和表结构 |

`rollback.sql` 的全量清理范围包含组件及子表、AI 任务及结果、文件记录、标签、扫描日志、审计日志、仓库配置及凭据、分类、业务系统、账号、角色、部门。它使用 DDL 删除结构，Oracle 会隐式提交，不能使用 `ROLLBACK` 撤销。表和序列不存在时跳过，其他错误立即终止。如果已完成部分删除，应排除错误后重新运行清理，再执行建表。

只清除自动扫描草稿时，建议先暂停自动扫描或停止后端，并备份数据库，然后执行 `@clear.sql`。脚本在锁冲突时整体回滚。筛选依据是草稿状态、无历史发布时间以及固定维护人“系统自动生成”，详情及执行前核对查询见 [Oracle 脚本说明](../../db/oracle/README.md#清除自动扫描草稿)。该脚本不清除扫描日志，同一 Git 提交需重新生成时使用页面的强制扫描。

## 3. 正式管理员初始化

在内网使用 JDK 21 执行 `java GeneratePasswordHash.java /opt/component-hub/app.jar`，交互输入初始密码并复制输出的 BCrypt 哈希。在 `dml_prod.sql` 开头填写工号、姓名、部门编码、部门名称和哈希，替换五个 `CHANGE_ME_*` 值。保留单引号，值内单引号写成两个。仅在受控部署副本中填写，禁止提交真实配置。旧库升级需要标记初始账号改密时，先将原管理员工号和原始哈希填入 `prepare-reliability.sql` 的两个占位符，保留占位符将跳过该账号的更新。

脚本只创建登录所需基础数据，不创建示例系统、分类、仓库、组件或其他测试账号。生产与测试初始化互斥，都要求全部应用表存在且为空；重复执行会报错并回滚，不覆盖已有账号、密码或业务数据。需要重新初始化时，应按下一节的全量重建流程操作。

## 4. 数据库执行步骤

SQL 文件使用 UTF-8。SQL*Plus 客户端设置与文件一致的编码。

```bash
export NLS_LANG=AMERICAN_AMERICA.AL32UTF8
cd /opt/component-hub/db/oracle
sqlplus /nolog
```

在 SQL*Plus 中连接应用 schema，密码由客户端提示输入。将主机、端口、服务名替换为正式值。

```sql
CONNECT COMPONENT_HUB@//DB_HOST:1521/DB_SERVICE
SELECT USER, SYS_CONTEXT('USERENV', 'DB_NAME') AS DB_NAME,
       SYS_CONTEXT('USERENV', 'SERVICE_NAME') AS SERVICE_NAME FROM DUAL;
```

### 4.1 清除旧测试数据并全量重建

停止全部服务并完成备份后，依次执行：

```sql
@rollback.sql
@ddl.sql
@dml_prod.sql
EXIT
```

`rollback.sql` 是彻底清除应用数据及结构，之后必须执行 `ddl.sql` 才能启动应用。`dml_prod.sql` 成功后自动提交并输出管理员资料，核对管理员工号、姓名、部门、角色和 `PASS` 提示。

### 4.2 全新空库

由 DBA 创建应用 schema、表空间和建表所需权限，使用该用户连接后执行：

```sql
@ddl.sql
@dml_prod.sql
EXIT
```

初始化后仅有一个正式部门、三个角色、一个管理员、一条用户角色关系以及关闭的扫描配置，所有业务表为空。`dml_test.sql` 不在生产执行。

### 4.3 清理后的恢复

全量清理中的 DDL 已提交，需要回退时使用本次维护前的数据库备份，并还原同时间点的上传文件。`test-data/` 中的旧业务恢复脚本不覆盖本次被删除的全部账号、配置及表结构。

## 5. 清理磁盘测试文件

数据库重建及初始化成功且备份确认可用后，处理测试上传文件、克隆缓存和 npm 缓存。以下示例假定旧环境也使用这些固定路径。如旧配置指向其他目录，先核对并替换。

为保留恢复能力，将旧目录移至备份目录，再创建空目录。移动成功后再继续启动服务。示例在 Linux 主机执行。

```bash
sudo install -d -m 0700 /var/backups/component-hub
cutover_stamp=$(date +%Y%m%d-%H%M%S)
sudo install -d -m 0700 "/var/backups/component-hub/$cutover_stamp"
for data_name in uploads repositories npm-cache; do
    if [ -e "/var/lib/component-hub/$data_name" ]; then
        sudo mv -- "/var/lib/component-hub/$data_name" "/var/backups/component-hub/$cutover_stamp/$data_name" || exit 1
    fi
    sudo install -d -o component-hub -g component-hub -m 0750 "/var/lib/component-hub/$data_name" || exit 1
done
```

新服务器请先执行步骤 6 的服务账号和目录创建命令，再执行本节。备份目录由运维按保留周期销毁。数据库和这些目录的回退需要成套进行。应用日志、预览构建日志和 Nginx 日志也可能含历史测试记录，停机时按企业日志留存规则归档。

## 6. 目录与生产配置

以下固定目录为本交付方案约定。已有同名服务账号可复用。

```bash
id component-hub >/dev/null 2>&1 || sudo useradd --system --home-dir /var/lib/component-hub --shell /usr/sbin/nologin component-hub
sudo install -d -o root -g component-hub -m 0750 /opt/component-hub /etc/component-hub
sudo install -d -o component-hub -g component-hub -m 0750 /var/lib/component-hub
sudo install -d -o component-hub -g component-hub -m 0750 /var/lib/component-hub/uploads /var/lib/component-hub/repositories /var/lib/component-hub/npm-cache
sudo install -d -o component-hub -g component-hub -m 0750 /home/logs/component-hub /home/logs/component-hub/preview-build
sudo install -d -o root -g root -m 0755 /var/www/component-hub
```

复制 JAR 和完整 dist 到步骤 1 的对应目录。JAR 和配置应由 root 管理，服务账号拥有读取权限。前端文件要保证 Nginx worker 可读。

```bash
sudo install -o root -g component-hub -m 0640 /opt/component-hub/deploy/application-prod.example.yml /etc/component-hub/application-prod.yml
sudo chmod 0640 /opt/component-hub/app.jar
sudo chown root:component-hub /opt/component-hub/app.jar
```

编辑 `/etc/component-hub/application-prod.yml`，替换所有 `CHANGE_ME`。其中包含数据库服务名及密码、模型网关与 Key、全新随机 JWT Secret、内网 npm 地址。JWT Secret 至少 32 字节，正式切换时使用新值，使测试环境已签发的 JWT 失效。认证会复查数据库账号、角色和版本；重建时仍应更换 JWT Secret，避免序列重置后旧令牌与新账号 ID 重合。

模型白名单使用 `component-hub.ai.models`，正式默认模型为 `Qwen3.6-27B-ascend`，可选 `deepseek-v4-flash`。模板中的空 `api-keys` 列表清除旧覆盖，使用 `spring.ai.openai.api-key` 中的正式 Key。网关 Base URL 按现有兼容接口约定填写。

配置加载命令如下，服务模板已包含相同参数。

```bash
java -jar /opt/component-hub/app.jar --spring.profiles.active=prod --spring.config.additional-location=file:/etc/component-hub/
```

外部文件命名为 `application-prod.yml`，公共配置从 JAR 加载。以前文档中自定义的 `COMPONENT_HUB_DB_PASSWORD` 等环境变量需要 YAML 映射才会生效，本交付模板采用固定值。正式配置只保存在受控内网位置。

## 7. 内网预览工具链

仅打包 JAR 和 dist，无法补齐服务器预览所需的 Node 工具链。Node、npm、Yarn、pnpm 必须位于 systemd 的 PATH 中。模板 PATH 为 `/usr/local/bin:/usr/bin:/bin`，`node-executable` 为 `/usr/bin/node`，Java 路径为 `/usr/bin/java`，请按服务器实际位置调整。建议使用与企业仓库验证过的 Node.js 22 LTS 和包管理器版本。

将交付的样式工具清单、锁文件复制到 `/opt/preview-style-tools/`。使用同一内网源安装受控工具，不要复制 Windows 的 `node_modules` 到 Linux。

同一工具目录中的 `@vue/compiler-sfc` 3.x 也用于校验模型生成的演示 SFC，Vue 2 仓库无需更换自身编译器。`component-hub.preview.demo.enabled` 默认开启，`model` 留空使用生产默认模型，正式模型调用统一使用 `component-hub.ai.execution.generation-timeout`（默认 10 分钟），排队单独计时；编译校验使用 `demo.validation-timeout`（默认 60 秒）。仓库解析完成依赖构建后生成演示文件，校验通过才加入预览包；失败保留原组件预览并记录 `demo-generation.log` / `demo-validation.log`。演示源码保存在服务端仓库缓存的 `.component-hub-preview/` 及预览包中，不提交回源仓库。更新部署后需重新解析并保存组件，已有预览不会自动生成演示。完整协议与限制见 [组件预览实现说明](../../docs/component-preview.md)。

```bash
sudo install -d -m 0755 /opt/preview-tools /opt/preview-style-tools
# 以有权写入 /opt 的部署账号执行，替换实际源地址。
export NPM_CONFIG_USERCONFIG=/etc/component-hub/preview.npmrc
npm install --prefix /opt/preview-tools --ignore-scripts --include=optional --no-audit --no-fund --registry=https://NPM_HOST/repository/npm-group/ esbuild@0.28.2
cd /opt/preview-style-tools
npm ci --replace-registry-host=always --include=optional --ignore-scripts --no-audit --no-fund --registry=https://NPM_HOST/repository/npm-group/
/opt/preview-tools/node_modules/.bin/esbuild --version
```

在 `/etc/component-hub/preview.npmrc` 中填写实际 scope、认证及 CA。该文件需允许 `component-hub` 读取，建议 `root:component-hub`、权限 `0640`。即使源无需认证，也创建空文件，因为配置显式指向该文件。所有 scope 和 tarball 下载都应指向同一内网镜像。Yarn 2+ 如需认证，请在受控服务账号环境配置，仓库内的 .yarnrc.yml 会被隔离。限制构建环境的网络出口，只放行内网镜像，防止重定向、传递依赖或包管理器自身下载访问外部地址。Git 凭据建议只读。

**上线检查**

1. 同步更新前端 dist 和后端 JAR，核对启动日志中的“已启用隔离预览 v2”。确认 bundle.enabled、trusted-build-environment、install-dependencies 已启用，style-tool-directory 指向上述工具目录。启用受信任构建前先落实隔离和出口限制。
2. 管理员进入“系统配置 → 预览设置”，配置内网镜像。首次读取 component-hub.preview.bundle.registry，保存后以 component-hub.preview.runtime.work-directory 下的 preview-settings.json 为准。默认目录为相对服务工作目录的 data/preview-runtime。请授予服务账号读写权限并持久化。每个实例独立保存和加载，不自动同步。
3. 保持 install-command 为空。兼容模式在副本内移除旧锁文件，按清单重新解析，具体版本可能变化。严格模式保留锁文件，遇到镜像外下载地址会拒绝安装。没有可用镜像时不会自动安装依赖。
4. 各选一个 Vue 2、Vue 3、React 组件重新解析，检查样式与交互，再决定是否覆盖自动草稿。留意 builds 和 profiles 缓存的磁盘使用量。维护时停止构建再清理过期副本，保留 preview-settings.json。

当前构建子进程与后端使用同一服务账号。专用主机或容器中，以低权限账号处理受控企业仓库，确认权限、挂载和网络范围后，才使用模板中的 `trusted-build-environment: true`。这个开关本身不建立隔离，systemd 权限限制也不会为每个仓库建立独立沙箱。涉及不可信仓库时，需要另行落实构建隔离。

### 按仓库选择 Node 并调用模型诊断

多运行环境功能通过 `component-hub.preview.runtime.enabled` 启用。交付生产模板默认关闭，待运维准备好多版本 Node 与包管理器后，再合并 `component-hub-server/config/preview-runtimes.example.yml` 中的 `runtime` 节点到现有 `component-hub.preview` 下，并设置 `enabled: true`。同一个 YAML 中每个顶层键保持一份。

模板提供 Node 22、Node 24 两套路径示例。版本以实际 `node` 和包管理器 CLI 的探测结果为准，路径按实际解压目录填写。`package-managers` 必须填写 npm、Yarn 或 pnpm 的 JS CLI 入口绝对路径，例如 `npm-cli.js`、`yarn.js`、`pnpm.cjs`。切换时由指定 Node 运行这些入口。企业仓库有其他 Node 或包管理器版本要求时，增加对应 profile，保证其 Node 与包管理器互相兼容。

后端会读取组件所属子包和 workspace 的 `engines`、`packageManager`，以及最近目录的 `.nvmrc`、`.node-version`。版本文件采用单行稳定版本或版本范围。`lts/*` 等别名需要在 profile 的 `aliases` 中显式登记。编译任务使用独立源码快照，各仓库、源码内容、运行环境分别缓存依赖。工作目录默认位于 `/var/lib/component-hub/preview-runtime`，当前 systemd 模板已给予该目录所在数据根目录写权限。

出现 Node 引擎、原生模块 ABI、OpenSSL、语法版本或包管理器选项错误时，模型可调用 `select_runtime` 选择另一套满足仓库声明的环境，或调用 `stop` 结束调整。默认复用生产模型网关及默认模型，`runtime.model` 可以指定现有白名单中的模型。每个任务最多调整两次，正式模型决策使用 `component-hub.ai.execution.runtime-timeout` 限时，默认 3 分钟，排队时间单独计算。模型不可用、超时或决策无效时保留构建错误。认证、404、网络、权限及锁文件问题会进入原有诊断流程。

安装、样式和依赖打包使用同一运行环境。模型的决策上下文包含版本要求、候选环境与脱敏的运行环境错误摘录。详细日志保存于 `/home/logs/component-hub/preview-build/<仓库摘要>/runtime-inventory.log`、`runtime-attempt-N.log`、`runtime-decision-N.log`，预览包的 `__preview_build__.json` 保存实际版本与尝试记录。

该功能复用现有 Java 任务执行器和子进程执行接口，提供独立磁盘工作区及进程级环境选择。构建任务继续使用服务账号，容器或独立 Worker 的操作系统隔离仍由部署环境提供。源码快照支持普通文件，检测到源码软链接、单文件超过 32 MB、总内容超过 512 MB 或超过 100000 个文件与目录时会给出明确错误。缓存清理应在相关构建任务停止后进行，并避开源码仓库目录。

### 低并发模型调用配置

当前网关默认并发 1、排队上限 20 分钟、生成上限 10 分钟，所有 Key 共用配额。参数模板见 `config/model-execution.example.properties`，可放入 `/etc/component-hub/model-execution.properties` 并在 systemd 的 `spring.config.additional-location` 后追加该文件；不会自动覆盖本机 YAML。模板包含完整的公司模型白名单，按实际网关配置。

多实例必须统一启用 Oracle 共享租约，并使用相同 scope/concurrency；首次升级执行 `prepare-reliability.sql` 时会自动补建 `AI_MODEL_LEASE`，已有业务数据无需清空。建表语句、启动参数、流式适配范围和 token 预算说明见 [预览文档的模型调用章节](../../docs/component-preview.md#22-内网模型的调度预算和重试)。当前内网 SQL 与真实模型仍需部署时验证，保守预算不是精确 tokenizer 计数。

## 8. 后端启动

### 手动后台启动

`start.sh` 适用于当前使用 `nohup` 的服务器，路径与本目录 systemd 模板保持一致。先按第 6 节准备账号、目录、`/opt/component-hub/app.jar` 和 `/etc/component-hub/application-prod.yml`，并填写真实内网配置。脚本使用 `prod`，日志目录固定由 `LOG_DIR` 覆盖参数指定，不沿用旧脚本中的 `oracle,local`。正式配置仍保留在内网，不需要提交 YAML。

```bash
sudo install -d -o component-hub -g component-hub -m 0750 /var/lib/component-hub/run
sudo install -o root -g component-hub -m 0750 /opt/component-hub/deploy/start.sh /opt/component-hub/start.sh
sudo -u component-hub env JAVA_HOME=/opt/jdk/jdk-21.0.11 /opt/component-hub/start.sh
```

Java 21 的实际目录按服务器修改；不设置 `JAVA_HOME` 时使用 PATH 中的 `java`，脚本会校验主版本。启动前先停止旧实例。脚本通过启动锁、PID 和健康地址检查防止重复启动；进程退出会清理本次 PID，健康检查超时则保留 PID 和进程供排查，不显示启动成功。默认健康地址为 `http://127.0.0.1:8080/actuator/health`，等待 120 秒；修改端口或 context-path 后同步设置 `HEALTH_URL`。Actuator 返回成功代表当前健康探针通过，不代表所有业务接口已验收。

可通过环境变量调整绝对路径：`APP_HOME`、`APP_JAR`、`CONFIG_DIR`、`LOG_DIR`、`RUN_DIR`，以及 `HEALTH_URL`、`START_TIMEOUT`。PID 位于 `/var/lib/component-hub/run/component-hub.pid`。运行日志为 `application.log`，错误堆栈为 `error.log`；启动阶段 JVM 或日志系统错误及控制台输出追加至 `console.log`，原日志不会在重启时清空。预览日志为 `preview-build/`。

手动模式的 `console.log` 使用配套 logrotate 规则归档（需安装并启用系统 logrotate 调度）；修改 `LOG_DIR` 时同步修改规则中的路径。Logback 自行归档 `application.log` 和 `error.log`。

```bash
sudo install -o root -g root -m 0644 /opt/component-hub/deploy/component-hub.logrotate /etc/logrotate.d/component-hub
tail -F /home/logs/component-hub/error.log /home/logs/component-hub/console.log
```

手动脚本与下面的 systemd 服务选择一种运行方式。需要由系统管理重启和进程生命周期时使用 systemd。

### systemd 启动

检查模板的 Java、Node 路径及 PATH 后安装服务。

```bash
sudo install -m 0644 /opt/component-hub/deploy/component-hub.service /etc/systemd/system/component-hub.service
sudo systemctl daemon-reload
sudo systemctl enable --now component-hub
sudo systemctl status component-hub --no-pager
curl --fail http://127.0.0.1:8080/actuator/health
```

服务通过 `prod` Profile 写入 `/home/logs/component-hub/application.log` 和 `error.log`，滚动文件位于 `archive/`。预览安装与打包日志位于 `/home/logs/component-hub/preview-build/`。启动阶段无法创建日志时查看 journal。

```bash
journalctl -u component-hub -n 100 --no-pager
tail -F /home/logs/component-hub/application.log /home/logs/component-hub/error.log
```

## 9. Nginx

将 `nginx.conf` 中 `CHANGE_ME_HOST` 改为正式域名或服务器 IP。默认路径 `/etc/nginx/conf.d/` 应由 Nginx 的 `http` 配置 include。80 端口如已有默认站点，运维需确认域名匹配关系。HTTPS 证书按企业入口规范配置。

```bash
sudo install -m 0644 /opt/component-hub/deploy/nginx.conf /etc/nginx/conf.d/component-hub.conf
sudo nginx -t
sudo systemctl reload nginx
```

模板保留 `/api` 转发前缀，为 SSE 关闭缓冲，支持 SPA 路由刷新。上传限制与后端默认最大请求 12 MB 对齐。`preview-vendor` 资源使用重新校验缓存，前端必须完整发布。启用 SELinux 的发行版需要按企业策略为静态目录设置上下文，并允许 Nginx 访问本机后端端口。

当前工程开放普通用户注册。如果生产只允许预置账号，可在 `/api/` 代理块前加入以下精确匹配规则。该规则会阻止注册请求，页面注册入口仍由现有前端展示。

```nginx
location = /api/auth/register {
    return 403;
}
```

## 10. 首次上线核对

1. 数据库结构及生产初始化脚本执行成功并提交，磁盘目录已切换为空目录，正式 JWT Secret 已替换。
2. 后端健康接口返回 `UP`，日志目录可写，生产 Profile 正确加载。
3. 使用内网配置的工号和初始密码登录，按提示修改密码并确认管理员权限。
4. 组件列表、AI 历史记录为空，旧测试账号无法登录。登录测试会产生新的正式审计记录，这是正常运行数据。
5. 管理端新增正式业务系统、分类和仓库配置。此前全部清理，需按正式情况重新配置。
6. 确认生产模型列表只显示两个公司模型，自动扫描保持关闭，手动解析一项实际组件，保存草稿并验证动态预览。
7. 如需扫描调度以管理员身份执行，在 SQL 中查询 `CHANGE_ME_EMPLOYEE` 对应的实际用户 ID，将其填入 `component-hub.ai.auto-draft.system-user-id` 后重启，再从管理页面开启自动扫描。

```sql
SELECT ID, EMPLOYEE_NO FROM SYS_USER WHERE EMPLOYEE_NO = 'CHANGE_ME_EMPLOYEE';
```

后续日常升级只更新 JAR、dist 和必要的配置或结构。全量清理流程会删除正式数据，应限定在本次生产初始化维护窗口。

## 11. 本交付的校验范围

SQL 按当前 Oracle 表结构检查清理覆盖范围，初始密码哈希使用与后端相同的 Spring Security BCrypt 编码器验证。正式 Oracle 上的事务执行、Linux 服务启动、Nginx 加载及企业网络访问仍需在内网部署时验证。执行前先在隔离的同版本测试 schema 中完整预演一次。
