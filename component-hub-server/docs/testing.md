# 本地测试资料

任务恢复、初始改密和不同仓库的内网验收矩阵见 [任务恢复与上线验收](reliability.md)。测试资料继续排除在生产交付之外。

示例仓库、测试备份及工具放在项目根目录 `test-data/`，内网交付白名单排除该目录。数据库脚本统一放在后端 `db/oracle/`，其中 `dml_test.sql` 也被生产交付白名单排除。正式清理和账号初始化使用 [生产部署资料](../deploy/production/README.md)，自动扫描草稿清理使用 `db/oracle/clear.sql`。

## 示例仓库

| 目录 | 用途 |
| --- | --- |
| `test-data/examples/workbench/` | 可复现的示例源码模板 |
| `test-data/repositories/workbench/` | 人工验收用独立 Git 仓库 |
| `test-data/repositories/nimbus/` | 原有预览回归夹具 |
| `test-data/tools/Initialize-WorkbenchRepository.ps1` | 从模板创建 Git main 仓库 |
| `test-data/tools/preview-test-tools/` | 真实 Yarn 1 回归工具及安装清单 |

已有仓库的源码和 Git 历史已保留。首次检出后尚无本地 Workbench 仓库时，在项目根目录执行以下命令。

```powershell
cd D:\Codex\ComponentHub
powershell -ExecutionPolicy Bypass -File .\test-data\tools\Initialize-WorkbenchRepository.ps1
cd .\test-data\repositories\workbench
npm ci
npm test
npm run dev
```

脚本要求目标为空。用 `-Destination D:\Codex\ComponentHub\test-data\repositories\workbench-copy` 可创建另一份仓库。

管理端本地仓库配置应填写以下地址和分支。

```text
file:///D:/Codex/ComponentHub/test-data/repositories/workbench
main
```

示例包含 Vue 3、TypeScript、Element Plus 工作台和八个可上传组件。优先解析 `src/components/HubButton/index.vue`、`MetricCard/index.vue`、`DashboardPanel/index.vue`。操作清单见 [示例项目说明](../../test-data/examples/workbench/README.md)。

## 测试数据与备份

- `test-data/runtime/uploads/` 保存本地上传文件。
- `test-data/runtime/repositories/` 保存本地扫描仓库缓存。
- `test-data/backups/` 保存历史测试业务数据和仓库备份。

本机配置的存储路径已同步更新。这些目录和本地 Git 测试仓库被 Git 忽略，应按需在本机保管。示例源码模板、测试工具安装清单和测试 SQL 可以随开发源码管理。

## 测试 SQL

| 文件 | 用途 |
| --- | --- |
| `component-hub-server/db/oracle/dml_test.sql` | 向空测试库写入演示部门、组件与账号 |
| `test-data/sql/clear-test-data.sql` | 保留基础配置，清理业务测试数据，等待手工提交 |
| `test-data/sql/reset-test-business-data.sql` | 创建带前缀备份表后清理测试业务数据 |
| `test-data/sql/restore-test-business-data.sql` | 恢复配套备份 |

连接 SQL*Plus 测试库后，根据目的选用脚本。测试初始化要求应用表完整且为空，不与 `dml_prod.sql` 同时执行；成功后自动提交。

```sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/ddl.sql
@D:/Codex/ComponentHub/component-hub-server/db/oracle/dml_test.sql
```

需要从头重建测试库时，先执行 `db/oracle/rollback.sql`，再执行上述两条。测试账号 `FE0001`、`FE1001`、`FE2001` 的密码均为 `HubSample_Only#742`，登录页不会预填。全量清理会删除应用表及全部数据，DDL 不能事务回滚。

单独清理业务数据时，执行脚本并核对输出后选择提交或回滚。

```sql
@D:/Codex/ComponentHub/test-data/sql/clear-test-data.sql
COMMIT;
-- 放弃清理时执行 ROLLBACK;
```

每次备份使用新的合法前缀。恢复仅适用于配套脚本要求的空业务数据状态。

```sql
@D:/Codex/ComponentHub/test-data/sql/reset-test-business-data.sql BK1105A_
-- 按需恢复对应备份
@D:/Codex/ComponentHub/test-data/sql/restore-test-business-data.sql BK1105A_
```

表范围和提交方式以脚本注释为准。需要清空账号及基础配置的正式切换使用后端 `db/oracle/rollback.sql`、`ddl.sql`、`dml_prod.sql`。

## 自动化测试

验收测试已使用新模板、仓库及 Yarn 工具路径。相关可选工具缺失时，用例按前置条件跳过。

后端可以单独复制到内网并执行 `mvn clean package`，无需携带项目根目录的 `test-data/`。`WorkbenchRepositoryAcceptanceTest` 在每个用例执行前检查示例仓库的 `package.json`；本地仓库及源码模板均未提供时，以明确原因跳过这 4 个可选验收用例。提供示例资料后仍执行原有断言，资料存在但文件缺失或解析结果异常仍会失败。其他单元测试继续正常运行，不全局关闭测试，也不把测试示例打入生产 JAR。

`PreviewDemoServiceTest` 中的真实 SFC 编译和非法源码校验需要 Node.js 及 `config/preview-style-tools/node_modules/@vue/compiler-sfc`，缺失时仅跳过这 10 个工具验收用例。数量/大小限制、文件保护、模型超时、禁用状态、无效 JSON 及编译器报错的回退逻辑通过受控响应独立验证，不依赖安装 npm 工具，也不因缺少编译器而让非法源码测试误通过。

`PreviewYarnLockRegistryTest` 覆盖 Yarn 1 旧源地址对齐、scope、npm 别名、CRLF、严格模式隔离及安装各结果下的输入恢复。`PreviewYarnRegistryRecoveryTest` 使用本机 HTTP 模拟中央仓库和真实 Yarn 1 验证：不可解析的旧域名不影响标准 npm 包的锁定版本安装，不查询包元数据，成功缓存可复用；同时保留 404 单次恢复和真实缺包的回归。测试不会连接公司内网源，现网认证、代理与证书仍需内网验证。

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn test
```
