# 新增与裁剪可选领域

本清单用于增删顶层业务领域。保留 `domains` 聚合模块、`platform-only` 隔离入口和现有 CI 工作流，`app` 统一依赖聚合模块。既有领域内开发模块见[模块开发指南](./module-development-guide.md)。

## 新增领域

1. 在 `smart-manage-server/domains/{领域}/pom.xml` 定义 `smart-manage-domain-{领域}`。在 `smart-manage-server/domains/pom.xml` 默认启用的 `current-domains` profile 中同时加入同名目录的 module 和对应 artifact 的 dependency。领域 JAR 须能传递到 `app` 的运行时依赖中。若将聚合依赖标为 `optional` 或 `test`，即使领域编译成功，可执行 JAR 也会缺少该领域。
2. 在领域的 `src/main/resources/META-INF/smart-manage/migration.properties` 声明与目录名一致的 `id`，按[平台与领域迁移链](./database.md#平台与领域迁移链)填写 `location`、`table`、`minimum-platform-version`。在 `src/main/resources/db/{领域}/migration` 提供独立且非空的迁移链。
3. 在 `smart-manage-web/src/domain/{领域}/` 建立同名目录，提供 `applicationHomes.ts`，按[页面注册约定](../architecture/page-registration-convention.md)为业务页面提供 `pageRegistration.ts`。
4. 在后端领域根目录添加 `AGENTS.md`，明确引用根目录与[平台后端规则](../../smart-manage-server/platform/AGENTS.md)。在领域的 `docs/{应用}/` 维护模块文档，补充[文档导航](../README.md)和适用的样板入口。

## 移除 Demo

1. 删除 `smart-manage-server/domains/demo` 和 `smart-manage-web/src/domain/demo`。Demo 的迁移、专属数据库测试和模块文档随目录一起删除。
2. 在 `smart-manage-server/domains/pom.xml` 的 `current-domains` profile 中删除 `demo` module 和 `smart-manage-domain-demo` dependency；保留聚合模块和 `platform-only` profile。
3. 更新 `README.md`、`docs/README.md` 和 `docs/development/module-pattern-catalog.md` 中的命令、样板与链接。同步清理 `docs/proposals/excel-import-export.md` 中指向采购申请的链接。
4. 从仓库根目录运行 `rg -n -i 'demo' .github scripts smart-manage-server smart-manage-web docs README.md` 核对剩余引用。保留裁剪、缺失领域拒绝和分块归属等通用测试，逐项判断测试夹具和第三方内容。

删除源码不会卸载已有数据库中的 Demo 表、Flyway 历史、应用、菜单、权限或演示部门。已有库按[数据库发布与升级规则](./database.md#正式发布与升级规则)另行设计迁移，禁止删除历史表或修改已执行脚本。

## 两端装配变更后

1. 核对本地和构建环境显式指定的 `SMART_MANAGE_DOMAINS`。未设置或设为 `all` 时前端自动发现当前所有领域，指定不存在的领域会失败。
2. 在 `smart-manage-web` 下按[质量验证](./verification.md)安装锁定依赖，清除 `SMART_MANAGE_DOMAINS` 后执行 `pnpm gen:registry`。所选领域缺少首页声明时，生成器会报错并保留原有两份清单。生成成功后，检查并提交默认装配的页面和首页注册表。
3. 从仓库根目录执行下方第一条命令，确认领域装配与文档链接检查均通过，再验证两种发行组合。

## 验证

在仓库根目录执行：

```powershell
pwsh -NoProfile -File scripts/verify-module-conventions.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/verify-baseline.tests.ps1
mvn -f smart-manage-server/pom.xml verify
mvn -f smart-manage-server/pom.xml -Pplatform-only verify
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/verify-baseline.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts/verify-baseline.ps1 -PlatformOnly
```

在 `smart-manage-web` 下分别以未设置 `SMART_MANAGE_DOMAINS`、显式 `SMART_MANAGE_DOMAINS=sys` 执行 `pnpm gen:registry`、`pnpm lint`、`pnpm format:check`、`pnpm test` 和 `pnpm build`。最后清除变量并重新生成两个注册表。数据库连接条件见[质量验证](./verification.md)。
