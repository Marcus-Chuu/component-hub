# 本地测试资料

测试资料统一放在项目根目录 `test-data/`，内网交付白名单排除该目录。正式清理和账号初始化使用 [生产部署资料](../deploy/production/README.md)。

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
| `test-data/sql/seed-data.sql` | 向空测试库写入演示部门、组件与账号 |
| `test-data/sql/clear-test-data.sql` | 保留基础配置，清理业务测试数据，等待手工提交 |
| `test-data/sql/reset-test-business-data.sql` | 创建带前缀备份表后清理测试业务数据 |
| `test-data/sql/restore-test-business-data.sql` | 恢复配套备份 |

连接 SQL*Plus 测试库后，根据目的选用脚本。初始种子只适用于空测试库。

```sql
@D:/Codex/ComponentHub/test-data/sql/seed-data.sql
```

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

表范围和提交方式以脚本注释为准。需要清空账号及基础配置的正式切换使用后端 `deploy/production/` 的专用脚本。

## 自动化测试

验收测试已使用新模板、仓库及 Yarn 工具路径。相关可选工具缺失时，用例按前置条件跳过。

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn test
```
