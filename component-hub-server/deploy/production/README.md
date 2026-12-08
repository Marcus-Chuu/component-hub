# Component Hub 内网生产部署

本流程面向 Linux、Oracle、Nginx 和 systemd。前后端由交付人员提前打包，再复制到内网。首次切换时清空全部测试业务数据、旧账号及基础配置，随后初始化正式管理员。

组件预览的完整实现流程、运行环境与 Vue 版本选择、保存机制及适配范围见 [组件预览实现说明](../../docs/component-preview.md)。

管理员用户管理入口为 `/admin/users`，操作说明见 [管理员用户管理](../../docs/user-management.md)。本次功能复用已有表结构，无新增 DDL；升级后所有旧登录凭证失效，用户需重新登录一次。账号注销使用逻辑删除，不会清理组件和历史业务记录。

正式账号为工号 `224493`，姓名 `chu`，部门为“投行应用研发部”，角色为 `ADMIN`。部门编码采用 `INVESTMENT_BANKING_DEV`。如企业有统一部门编码，首次执行前同时修改 `initialize-production.sql` 和 `verify-production.sql` 中的该值。

## 1. 交付内容

| 交付项 | 源工程位置 | 服务器位置 |
| --- | --- | --- |
| 后端 JAR | `component-hub-server/target/component-hub-server-0.1.0-SNAPSHOT.jar` | `/opt/component-hub/app.jar` |
| 前端完整 dist | `component-hub-web/dist/` | `/var/www/component-hub/` |
| 本文档及同目录文件 | `component-hub-server/deploy/production/` | `/opt/component-hub/deploy/` |
| 全量表结构及升级 SQL | `component-hub-server/db/oracle/` | `/opt/component-hub/db/oracle/` |
| 样式工具清单及锁文件 | `component-hub-server/config/preview-style-tools/` | `/opt/preview-style-tools/` |
| 多运行环境配置模板 | `component-hub-server/config/preview-runtimes.example.yml` | 合并到 `/etc/component-hub/application-prod.yml` |

内网交付范围见 [目录与交付清单](../../docs/file-layout.md)。完成构建后可运行同目录 `New-IntranetDelivery.ps1`，按白名单复制交付文件到独立目录。

前端需完整复制 `dist`，包含 `assets`、`preview-vendor` 和字体文件。JAR 中应包含 Oracle JDBC 与 `orai18n`，当前 Maven 配置已声明这两项依赖。

服务器准备 JDK 21、Nginx、SQL*Plus 或兼容 SQLcl 客户端。动态预览还需要 Linux 对应架构的 Node.js、npm，以及仓库实际使用的 Yarn/pnpm。服务账号应能访问 Oracle、模型网关、企业 Git 和私有 npm 源。包管理器及其所需版本应提前准备，避免首次预览时在线下载包管理器。

## 2. 停机与备份

这是首次从测试数据切换正式数据的流程。执行数据脚本前，关闭页面入口并停止连接同一数据库的全部后端实例，包括其他服务器和开发机实例。

```bash
sudo systemctl stop component-hub
```

由 DBA 完成 `COMPONENT_HUB` schema 的 Data Pump 导出或等效可恢复备份，并记录恢复方法。同步备份实际配置的上传目录、仓库缓存和外部配置。备份应覆盖正式操作前的同一停机时间点。

| 脚本 | 执行效果 |
| --- | --- |
| `reset-production-data.sql` | 删除当前结构全部 27 张应用表中的数据，再插入停用的自动扫描配置 |
| `initialize-production.sql` | 初始化正式部门、ADMIN/MAINTAINER/USER 三个角色和正式账号 |
| `verify-production.sql` | 验证业务表为空、仅有正式管理员及对应部门、自动扫描关闭 |

清理范围包含所有组件及子表、AI 任务及结果、文件记录、标签、扫描日志、全部审计日志、仓库配置及凭据、分类、业务系统、账号、角色、部门。清理脚本使用普通 `DELETE`，锁定全部目标表后才开始删除。主键序列继续递增。

这三个脚本都不自动提交。错误会回滚当前事务并退出 SQL*Plus。初始化与核对脚本出错时，同一会话中尚未提交的数据清理也会回滚。大库需要 DBA 预先确认 UNDO 空间和维护窗口。旧备份表、导出文件和日志仍可能含测试信息，应按企业备份保留策略另行管理。

## 3. 生成正式账号密码哈希

在内网交互终端使用交付 JAR 生成 BCrypt 哈希。生成器直接加载该 JAR 内的 Spring Security 库，使用与登录逻辑一致的 BCrypt 强度 10，并在输出前验证哈希。整个步骤可离线运行。

```bash
cd /opt/component-hub/deploy
java GeneratePasswordHash.java /opt/component-hub/app.jar
```

按提示输入并确认密码，输入过程隐藏。密码要求 8～64 个字符且 UTF-8 编码不超过 72 字节。复制输出的完整 60 字符哈希，替换 `initialize-production.sql` 中唯一的 `REPLACE_WITH_BCRYPT_HASH`，保留 SQL 的单引号。该占位符未替换时，初始化会报错并回滚。

当前工程提供登录与注册，尚无用户自助修改密码入口。初始密码应通过企业认可渠道交付，后续密码调整可更新该账号的 BCrypt 哈希。单独重复执行初始化脚本会将 `224493` 的密码重置为脚本中的哈希，并把其角色精确设为 `ADMIN`。

## 4. 数据库执行步骤

SQL 文件使用 UTF-8。SQL*Plus 客户端设置与文件一致的编码，Oracle 服务端可继续使用自身字符集。

```bash
export NLS_LANG=AMERICAN_AMERICA.AL32UTF8
cd /opt/component-hub/deploy
sqlplus /nolog
```

在 SQL*Plus 中连接正式 schema，密码由客户端提示输入。将以下主机、端口、服务名替换为正式值。

```sql
CONNECT COMPONENT_HUB@//DB_HOST:1521/DB_SERVICE
SELECT USER, SYS_CONTEXT('USERENV', 'DB_NAME') AS DB_NAME,
       SYS_CONTEXT('USERENV', 'SERVICE_NAME') AS SERVICE_NAME FROM DUAL;
```

### 4.1 已存在测试数据的数据库

确认目标库和备份无误后，在同一个 SQL*Plus 会话中依次执行。

```sql
@reset-production-data.sql STOPPED_AND_BACKED_UP
@initialize-production.sql
@verify-production.sql
```

核对输出应显示工号 `224493`、姓名 `chu`、部门“投行应用研发部”、角色 `ADMIN`，并出现 `PASS`。随后手动选择提交或回滚。

```sql
COMMIT;
-- 如需放弃，执行 ROLLBACK;，随后退出。
EXIT
```

这组脚本限当前 `COMPONENT_HUB` 表结构。如果清理预检提示缺表，先在独立维护步骤中完成对应版本的 DDL 升级，再重新执行本流程。`ddl/upgrade-auto-draft-setting.sql` 与 `ddl/upgrade-component-code-reuse.sql` 是现有独立升级脚本，需根据数据库版本评估。DDL 会产生隐式提交，应在清理事务开始前完成。

### 4.2 全新空库

先由 DBA 创建 `COMPONENT_HUB` 用户、表空间和建表所需权限，使用该用户连接。在空 schema 中执行全量结构，然后初始化正式信息。

```sql
@/opt/component-hub/db/oracle/ddl/schema.sql
@initialize-production.sql
@verify-production.sql
COMMIT;
EXIT
```

全量结构脚本自身包含 DDL 和提交，适用于空 schema。生产初始化使用本文中的正式脚本，工程根目录 `test-data/sql/seed-data.sql` 用于本地演示数据，生产交付目录排除 `test-data/`。

### 4.3 提交后的恢复

如果尚未提交，在原会话执行 `ROLLBACK;` 即可恢复数据库数据。提交后需要使用步骤 2 的数据库备份恢复，并还原匹配时间点的上传文件。已有的 `restore-test-business-data.sql` 只配套旧的业务数据备份清理脚本，恢复范围覆盖不到本次被删除的全部账号及基础配置。

## 5. 清理磁盘测试文件

数据库提交成功且备份确认可用后，处理测试上传文件、克隆缓存和 npm 缓存。以下示例假定旧环境也使用这些固定路径。如旧配置指向其他目录，先核对并替换。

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

编辑 `/etc/component-hub/application-prod.yml`，替换所有 `CHANGE_ME`。其中包含数据库服务名及密码、模型网关与 Key、全新随机 JWT Secret、内网 npm 地址。JWT Secret 至少 32 字节，正式切换时使用新值，使测试环境已签发的 JWT 失效。当前认证将角色写入 JWT，数据库清理本身无法使已签发令牌立即失效。

模型白名单使用 `component-hub.ai.models`，正式默认模型为 `Qwen3.6-27B-ascend`，可选 `deepseek-v4-flash`。模板中的空 `api-keys` 列表清除旧覆盖，使用 `spring.ai.openai.api-key` 中的正式 Key。网关 Base URL 按现有兼容接口约定填写。

配置加载命令如下，服务模板已包含相同参数。

```bash
java -jar /opt/component-hub/app.jar --spring.profiles.active=prod --spring.config.additional-location=file:/etc/component-hub/
```

外部文件命名为 `application-prod.yml`，公共配置从 JAR 加载。以前文档中自定义的 `COMPONENT_HUB_DB_PASSWORD` 等环境变量需要 YAML 映射才会生效，本交付模板采用固定值。正式配置只保存在受控内网位置。

## 7. 内网预览工具链

仅打包 JAR 和 dist，无法补齐服务器预览所需的 Node 工具链。Node、npm、Yarn、pnpm 必须位于 systemd 的 PATH 中。模板 PATH 为 `/usr/local/bin:/usr/bin:/bin`，`node-executable` 为 `/usr/bin/node`，Java 路径为 `/usr/bin/java`，请按服务器实际位置调整。建议使用与企业仓库验证过的 Node.js 22 LTS 和包管理器版本。

将交付的样式工具清单、锁文件复制到 `/opt/preview-style-tools/`。使用同一内网源安装受控工具，不要复制 Windows 的 `node_modules` 到 Linux。

同一工具目录中的 `@vue/compiler-sfc` 3.x 也用于校验模型生成的演示 SFC，Vue 2 仓库无需更换自身编译器。`component-hub.preview.demo.enabled` 默认开启，`model` 留空使用生产默认模型，`timeout` 默认 30 秒、上限 60 秒。仓库解析完成依赖构建后生成演示文件，校验通过才加入预览包；失败保留原组件预览并记录 `demo-generation.log` / `demo-validation.log`。演示源码保存在服务端仓库缓存的 `.component-hub-preview/` 及预览包中，不提交回源仓库。更新部署后需重新解析并保存组件，已有预览不会自动生成演示。完整协议与限制见 [组件预览实现说明](../../docs/component-preview.md)。

```bash
sudo install -d -m 0755 /opt/preview-tools /opt/preview-style-tools
# 以有权写入 /opt 的部署账号执行，替换实际源地址。
export NPM_CONFIG_USERCONFIG=/etc/component-hub/preview.npmrc
npm install --prefix /opt/preview-tools --ignore-scripts --include=optional --no-audit --no-fund --registry=https://NPM_HOST/repository/npm-group/ esbuild@0.28.2
cd /opt/preview-style-tools
npm ci --ignore-scripts --no-audit --no-fund --registry=https://NPM_HOST/repository/npm-group/
/opt/preview-tools/node_modules/.bin/esbuild --version
```

在 `/etc/component-hub/preview.npmrc` 中填写实际 scope、认证及 CA。该文件需允许 `component-hub` 读取，建议 `root:component-hub`、权限 `0640`。即使源无需认证，也创建空文件，因为配置显式指向该文件。私有 scope 和 tarball 下载可能需要各自对应的源和凭据。Yarn 2+ 使用其 `.yarnrc.yml` 提供认证及 scope 配置。

预览模板采用用户已选择的非严格锁文件策略，`install-command` 留空，根据各仓库自动选择包管理器。Yarn 1 遇到旧 tarball 404 时可在同一内网源重新解析一次。如果源中实际没有对应包，需要内网 npm 管理员补齐元数据和包文件。

当前构建子进程与后端使用同一服务账号。专用主机或容器中，以低权限账号处理受控企业仓库，确认权限、挂载和网络范围后，才使用模板中的 `trusted-build-environment: true`。这个开关本身不建立隔离，systemd 权限限制也不会为每个仓库建立独立沙箱。涉及不可信仓库时，需要另行落实构建隔离。

### 按仓库选择 Node 并调用模型诊断

多运行环境功能通过 `component-hub.preview.runtime.enabled` 启用。交付生产模板默认关闭，待运维准备好多版本 Node 与包管理器后，再合并 `component-hub-server/config/preview-runtimes.example.yml` 中的 `runtime` 节点到现有 `component-hub.preview` 下，并设置 `enabled: true`。同一个 YAML 中每个顶层键保持一份。

模板提供 Node 22、Node 24 两套路径示例。版本以实际 `node` 和包管理器 CLI 的探测结果为准，路径按实际解压目录填写。`package-managers` 必须填写 npm、Yarn 或 pnpm 的 JS CLI 入口绝对路径，例如 `npm-cli.js`、`yarn.js`、`pnpm.cjs`。切换时由指定 Node 运行这些入口。企业仓库有其他 Node 或包管理器版本要求时，增加对应 profile，保证其 Node 与包管理器互相兼容。

后端会读取组件所属子包和 workspace 的 `engines`、`packageManager`，以及最近目录的 `.nvmrc`、`.node-version`。版本文件采用单行稳定版本或版本范围。`lts/*` 等别名需要在 profile 的 `aliases` 中显式登记。编译任务使用独立源码快照，各仓库、源码内容、运行环境分别缓存依赖。工作目录默认位于 `/var/lib/component-hub/preview-runtime`，当前 systemd 模板已给予该目录所在数据根目录写权限。

出现 Node 引擎、原生模块 ABI、OpenSSL、语法版本或包管理器选项错误时，模型可调用 `select_runtime` 选择另一套满足仓库声明的环境，或调用 `stop` 结束调整。默认复用生产模型网关及默认模型，`runtime.model` 可以指定现有白名单中的模型。每个任务最多调整两次，模型决策通过 `decision-timeout` 限时，默认 30 秒、上限 60 秒。模型不可用、超时或决策无效时保留构建错误。认证、404、网络、权限及锁文件问题会进入原有诊断流程。

安装、样式和依赖打包使用同一运行环境。模型的决策上下文包含版本要求、候选环境与脱敏的运行环境错误摘录。详细日志保存于 `/home/logs/component-hub/preview-build/<仓库摘要>/runtime-inventory.log`、`runtime-attempt-N.log`、`runtime-decision-N.log`，预览包的 `__preview_build__.json` 保存实际版本与尝试记录。

该功能复用现有 Java 任务执行器和子进程执行接口，提供独立磁盘工作区及进程级环境选择。构建任务继续使用服务账号，容器或独立 Worker 的操作系统隔离仍由部署环境提供。源码快照支持普通文件，检测到源码软链接、单文件超过 32 MB、总内容超过 512 MB 或超过 100000 个文件与目录时会给出明确错误。缓存清理应在相关构建任务停止后进行，并避开源码仓库目录。

## 8. 后端 systemd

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

1. 数据库初始化事务核对通过并提交，磁盘目录已切换为空目录，正式 JWT Secret 已替换。
2. 后端健康接口返回 `UP`，日志目录可写，生产 Profile 正确加载。
3. 使用工号 `224493` 和在内网设置的密码登录，确认姓名、部门、管理员权限。
4. 组件列表、AI 历史记录为空，旧测试账号无法登录。登录测试会产生新的正式审计记录，这是正常运行数据。
5. 管理端新增正式业务系统、分类和仓库配置。此前全部清理，需按正式情况重新配置。
6. 确认生产模型列表只显示两个公司模型，自动扫描保持关闭，手动解析一项实际组件，保存草稿并验证动态预览。
7. 如需扫描调度以管理员身份执行，在 SQL 中查询 `224493` 对应的实际用户 ID，将其填入 `component-hub.ai.auto-draft.system-user-id` 后重启，再从管理页面开启自动扫描。

```sql
SELECT ID, EMPLOYEE_NO FROM SYS_USER WHERE EMPLOYEE_NO = '224493';
```

后续日常升级只更新 JAR、dist 和必要的配置或结构。全量清理流程会删除正式数据，应限定在本次生产初始化维护窗口。

## 11. 本交付的校验范围

SQL 按当前 Oracle 表结构检查清理覆盖范围和外键删除顺序，密码工具使用交付 JAR 中的 BCrypt 库验证。正式 Oracle 上的事务执行、Linux 服务启动、Nginx 加载及企业网络访问仍需在内网部署时验证。执行前先在隔离的同版本测试 schema 中完整预演一次。
