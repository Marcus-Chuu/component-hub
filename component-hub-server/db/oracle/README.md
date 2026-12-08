# Oracle 数据库脚本

当前目录保存正式环境使用的结构和升级脚本。

```text
db/oracle/ddl/
├── schema.sql                         空 schema 的完整结构
├── rollback.sql                       删除应用表和序列
├── upgrade-auto-draft-setting.sql      自动扫描配置升级
└── upgrade-component-code-reuse.sql    组件编码复用升级
```

正式账号与数据初始化步骤见 [生产部署文档](../../deploy/production/README.md)。

| 正式脚本 | 用途 |
| --- | --- |
| `reset-production-data.sql` | 清空旧业务数据、账号及基础配置，保留结构，等待手工提交 |
| `initialize-production.sql` | 录入正式部门、角色及工号 224493 的管理员 |
| `verify-production.sql` | 首次初始化后核对结果 |

空库先执行 `ddl/schema.sql`，再按部署文档生成密码哈希、初始化正式账号并核对。已有库按当前结构版本选择升级或数据清理流程。DDL 与 DML 的提交边界分别管理，`rollback.sql` 用于专门的全量重建流程。

演示种子、本地测试清理与恢复脚本已移到工程根目录 `test-data/sql/`，用法见 [本地测试说明](../../docs/testing.md)。
