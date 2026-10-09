# Oracle 数据库脚本

脚本按「结构（DDL）」与「测试数据（DML）」拆分为两个目录，执行时先 DDL 后 DML。

## 目录说明

```text
db/oracle/
├── ddl/
│   ├── rollback.sql    回退脚本：清空全部表与序列（内网重装用）
│   └── schema.sql      建表结构、约束、序列、触发器、索引，含表与字段注释，末尾含序列完整性修复
└── dml/
    ├── seed-data.sql   初始演示数据（仅新建测试环境人工执行）
    ├── reset-test-business-data.sql     事务备份后清理测试业务数据，保留基础配置
    └── restore-test-business-data.sql   在空业务库中恢复对应备份
```

## 执行顺序

首次全新安装：

```sql
@ddl/schema.sql
@dml/seed-data.sql
```

内网重装（先清空再重建）：

```sql
@ddl/rollback.sql
@ddl/schema.sql
@dml/seed-data.sql
```

> 说明：`schema.sql` 的列已按最终态定义，`DEPT_ID/ICON_NAME/REMARK`、`BRANCH_NAME/GUIDANCE/FILE_ID`、`ACCESSIBILITY_GUIDE/COMPATIBILITY_GUIDE` 等增量字段已直接并入对应 `CREATE TABLE`，`FILE_OBJECT` 提前到 `AI_PARSE_TASK` 之前以支撑外键，因此不再需要 `ALTER TABLE` 增量语句。
>
> `seed-data.sql` 的分类 `DEPT_ID` 已并入分类 INSERT，因此分类数据自包含部门归属，无需再单独 UPDATE。
