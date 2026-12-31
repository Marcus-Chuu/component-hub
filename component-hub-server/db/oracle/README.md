# Oracle 数据库脚本

**自动扫描存量升级** 先备份并停服。尚未完成任务恢复升级时先执行下述 `prepare-reliability.sql`，然后执行 [prepare-auto-scan.sql](../../deploy/production/prepare-auto-scan.sql)，再部署新 JAR 和 dist。增量脚本保留原有数据，添加覆盖策略列并扩展扫描日志状态。已有库无需清库、重建或重新初始化。新库完整 `ddl.sql` 已包含这些变更。

本次版本为任务恢复和初始改密补充了字段。已有生产库停机后执行 [prepare-reliability.sql](../../deploy/production/prepare-reliability.sql)，无需清空业务数据。新库直接执行下述完整结构和生产初始化脚本。具体行为见 [任务恢复与上线验收](../../docs/reliability.md)。

结构重建、初始化和草稿清理脚本统一放在本目录。使用 SQL*Plus / SQLcl 以应用 schema 的所有者连接，编码使用 UTF-8。脚本中的 `/` 是 PL/SQL 块的执行分隔符。

| 文件 | 用途 |
| --- | --- |
| `rollback.sql` | 删除全部 28 张应用表及数据、26 个序列，表上的触发器、索引和约束随表删除 |
| `ddl.sql` | 创建当前版本完整结构：28 张表、26 个序列、26 个主键触发器、约束、索引和注释；不插入数据 |
| `dml_prod.sql` | 初始化正式部门、三个系统角色、管理员 （在内网副本中配置） 和停用的自动扫描配置，无测试数据 |
| `dml_test.sql` | 仅测试库执行，初始化演示部门、系统、分类、12 个组件、组件文档及三个测试账号 |
| `clear.sql` | 物理删除自动扫描标记的未发布草稿及关联数据，保留其他数据和表结构 |

## 清除自动扫描草稿

`clear.sql` 按 `STATUS = 'DRAFT'`、`PUBLISHED_AT IS NULL`、`MAINTAINER_NAME = '系统自动生成'` 同时筛选。包括符合条件的逻辑删除记录，清理后组件编码可重新使用。已发布或有历史发布时间的组件保留。

当前库没有独立的扫描来源字段，筛选依据是自动扫描写入的固定维护人名称。人工草稿若使用相同名称也会被选中，已经改为其他维护人的扫描草稿不会命中。执行前可单独运行下面的只读查询核对范围。

```sql
SELECT ID, CODE, NAME, SYSTEM_ID, MAINTAINER_NAME, DELETED, CREATED_AT
FROM COMPONENT
WHERE STATUS = 'DRAFT'
  AND PUBLISHED_AT IS NULL
  AND MAINTAINER_NAME = '系统自动生成'
ORDER BY ID;
```

建议先暂停自动扫描或停止后端，并备份数据库，然后在本目录执行以下脚本。脚本使用排他锁保护删除，后端仍运行时若存在并发写入会报错并整体回滚。

```sql
@clear.sql
```

脚本先锁定组件及其关联表，再删除属性、事件、插槽、方法、CSS 变量、依赖、示例、预览、图片关系、标签关系及浏览统计，最后删除组件。全部删除成功后自动提交，锁冲突或 DML 失败时整体回滚，重复执行时无匹配记录则删除零行。

用户、部门、分类、业务系统、仓库配置、共享标签、上传文件及磁盘缓存、AI 解析任务、扫描日志和审计记录均保留。扫描日志中的成功提交号仍然有效，同一 Git 提交需要重新生成时，在自动扫描页面执行强制扫描。重新启用扫描后，后续代码变化也可能再次生成草稿。

## 生产初始化

全新空 schema 只执行后两条。需要彻底清除旧数据并重建时，先停止全部后端实例、完成备份，再执行第一条。

```sql
@rollback.sql
@ddl.sql
@dml_prod.sql
```

`rollback.sql` 删除结构与数据，Oracle DDL 隐式提交，不能通过事务回滚恢复。它只操作固定的应用对象清单，对不存在的对象忽略错误，权限或锁冲突等其他错误立即终止。它不清理磁盘上的上传文件、仓库缓存或其他表。

执行前按[部署说明](../../deploy/production/README.md)在内网副本中填写管理员资料、部门和 BCrypt 哈希。成功后脚本自动提交并输出管理员资料。

生产与测试 DML 都要求应用表完整且为空，先锁定并检查全部应用表，再写入数据；失败回滚并退出。重复执行不会覆盖已有用户或重置密码。两份 DML 二选一，不能在生产初始化后追加测试种子。

## 测试初始化

在独立测试 schema 中执行：

```sql
@rollback.sql
@ddl.sql
@dml_test.sql
```

测试账号为 `FE0001`（ADMIN）、`FE1001`（MAINTAINER）、`FE2001`（USER），密码均为 `HubSample_Only#742`。测试数据的显式主键小于 1000，应用序列从 1000 开始，后续新增数据不会与测试种子冲突。自动扫描默认关闭。

`dml_test.sql` 保留在源码中，内网生产交付脚本明确排除该文件及根目录的 `test-data/`。本地测试数据清理、备份和示例仓库见 [本地测试说明](../../docs/testing.md)。

完整 Linux 部署步骤见 [生产部署文档](../../deploy/production/README.md)。

`AI_MODEL_LEASE` 是可选多实例模型限流的运行租约表，不需要手工刷数。完整 `ddl.sql` 和已有环境的 `prepare-reliability.sql` 均会建立此表。启用共享限流时，按 [预览文档](../../docs/component-preview.md#多实例共享配额) 统一配置所有实例，无需清空业务数据或重建其他表。
