# 目录与内网交付清单

本次交付包含 `docs/reliability.md`、保留数据的任务恢复和自动扫描升级脚本 `deploy/production/prepare-reliability.sql`、`deploy/production/prepare-auto-scan.sql` 和可选 `preview-sandbox.sh`，均纳入交付白名单。数据库初始化入口继续保存在 `db/oracle/`，新增的 `clear.sql` 用于单独清除自动扫描标记的未发布草稿，也纳入交付白名单。

## 工程目录

```text
ComponentHub/
├── component-hub-server/
│   ├── README.md
│   ├── docs/                        项目文档
│   ├── deploy/production/           正式部署脚本、配置及说明
│   ├── db/oracle/                   rollback.sql、ddl.sql、dml_prod.sql、dml_test.sql、clear.sql
│   ├── config/                      部署模板与样式工具清单
│   ├── src/                         后端源码与自动化测试源码
│   └── target/*.jar                 最终后端包
├── component-hub-web/
│   ├── src/、public/、scripts/       前端源码与运行资源
│   ├── node_modules/                已安装的本机构建依赖
│   └── dist/                        最终前端产物
└── test-data/                       本地测试资料，整目录排除内网交付
    ├── examples/workbench/          示例源码模板
    ├── repositories/workbench/      Workbench Git 测试仓库
    ├── repositories/nimbus/         Nimbus 回归测试仓库
    ├── runtime/uploads/             测试上传文件
    ├── runtime/repositories/        扫描仓库缓存
    ├── backups/                     历史测试数据和仓库备份
    ├── sql/                         测试清理和恢复 SQL
    └── tools/                       示例初始化脚本与测试工具
```

示例仓库自带的 README、组件说明和 Git 历史随测试资料保留，它们属于测试夹具内容。项目维护文档入口统一为本目录的 `index.md`。

本机上传和仓库缓存配置已指向 `test-data/runtime/`，重启本地服务后生效。数据库中已有的本地 `file://` 仓库配置属于业务数据，手工验收前按 [测试说明](testing.md) 更新为新地址。

## 中间产物与最终产物

classes、generated-sources、Maven 状态、测试报告、临时校验程序、历史日志及 TypeScript/Vite 缓存均可重新生成。运行构建或测试后，这些目录会再次生成。

保留最终 JAR、前端 dist、源码、锁文件、已安装依赖、生产部署资料和本地客户端/IDE 配置。已有 JAR/dist 可能来自此前构建，交付前应重新构建，确保包含最新改动。

## 内网交付白名单

| 文件或目录 | 用途 |
| --- | --- |
| `component-hub-server/target/component-hub-server-0.1.0-SNAPSHOT.jar` | 后端包 |
| `component-hub-web/dist/` | 完整前端站点和预览资源 |
| `component-hub-server/deploy/production/` | 部署说明、配置、服务及 Nginx 模板 |
| `component-hub-server/db/oracle/rollback.sql`、`ddl.sql`、`dml_prod.sql`、`README.md` | 全量重建与生产初始化 |
| `component-hub-server/db/oracle/clear.sql` | 单独清除自动扫描标记的未发布草稿，保留其他数据 |
| `component-hub-server/config/*.example.yml` | 无密钥配置模板 |
| `component-hub-server/config/model-execution.example.properties` | 模型队列、时限、预算和可选流式配置模板，不含凭据 |
| `component-hub-server/config/preview-style-tools/package*.json` | Linux 工具链安装清单 |
| [系统使用手册](系统使用手册.md) 和配图 `docs/images/guide/`、本说明、组件预览实现说明与管理员用户管理说明 | 用户操作、交付范围和功能说明 |

交付范围排除 `db/oracle/dml_test.sql`、`test-data/`、源码测试目录、`node_modules`、临时目录、日志、编译缓存和本机敏感配置。正式数据库密码、模型 Key、JWT Secret 和 npm 认证在内网填写。

## 按白名单导出

在项目根目录完成构建，再运行导出脚本。

```powershell
cd D:\Codex\ComponentHub\component-hub-server
mvn package
cd ..\component-hub-web
npm run build
cd ..
powershell -ExecutionPolicy Bypass -File .\component-hub-server\deploy\production\New-IntranetDelivery.ps1
```

脚本检查已有 JAR/dist 与源码的时间，使用白名单复制文件。默认输出到项目根目录 `intranet-delivery/`，目标必须为空或尚不存在。可以用 `-OutputDirectory` 指定项目根目录下的其他直接子目录，使用 `-WhatIf` 查看复制计划。

生成目录保留工程相对结构，整个 `test-data/` 不在白名单中。将独立交付目录拷入内网后，按 [生产部署文档](../deploy/production/README.md) 放置文件。
