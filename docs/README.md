# Smart Manage 文档

本文档集按架构、设计、开发操作、领域语义和提案分区。相同内容只保留一个权威来源，其他位置使用链接引用。
架构总览可以保留稳定结论的简短摘要，检查清单可以将权威规则转换为验收项；摘要和清单必须链接权威文档，不得独立扩展或改写规则。

## 按任务阅读

生效文档规定应遵守的约束，代码和测试用于核实实现现状。两者不一致时，应区分文档过时与实现缺陷；不得通过修改文档把实现缺陷合法化。

已加载且未变化的规则无需重复读取。无需在每次改动前通读全部文档。先按任务阅读最小必要集合，再跟随文内链接进入安全、部署或领域细节。

| 任务 | 首先阅读 | 按需补充 |
| --- | --- | --- |
| 理解项目整体设计 | [架构总览](./architecture/overview.md) | 对应的前端、后端、安全或部署架构 |
| 选择业务开发方式、设计对象或交付应用 | [开发平台与业务对象](./architecture/development-platform.md) | [平台功能与可选领域](#平台功能与可选领域)中的开发平台、工作流和业务样板 |
| 修改普通后端代码 | [后端架构](./architecture/backend.md)、[质量验证](./development/verification.md) | 对应领域模块文档 |
| 修改桌面管理端页面或交互 | [前端架构](./architecture/frontend.md)、[前端设计规范](./design/README.md)、[前端页面指南](./development/frontend-page-guide.md)、[质量验证](./development/verification.md) | [页面注册约定](./architecture/page-registration-convention.md)、[模块样板目录](./development/module-pattern-catalog.md) |
| 设计前端、调整视觉或组件适配 | [前端设计规范](./design/README.md)、[组件适配与升级边界](./design/adaptation-boundaries.md) | 按端阅读设计章节；未采纳试样不作新硬要求 |
| 手机浏览器、小程序的规划与接入 | [移动端规范](./mobile/README.md)、[质量验证](./development/verification.md#移动端验证边界) | 按实际接口补读后端、安全、对象范围和隐私契约；不套用桌面页面注册与组件契约 |
| 新增或显著扩展业务模块 | [模块开发指南](./development/module-development-guide.md)、[模块样板目录](./development/module-pattern-catalog.md)、对应领域文档 | 新聚合再使用[业务聚合检查清单](./development/business-aggregate-checklist.md) |
| 设计单据状态与流转 | [单据状态架构](./architecture/bill-status.md)、对应领域文档 | 涉及审批时查阅[已装配领域的接入说明](#平台功能与可选领域) |
| 认证、权限或高风险能力 | [安全架构](./architecture/security.md) | [登录保护](./architecture/login-protection.md)、[功能与权限](./architecture/feature-and-permission.md)、[数据权限](./architecture/data-permission.md)、[数据脱敏](./architecture/data-masking.md) |
| 数据库或迁移 | [数据库开发](./development/database.md)、[质量验证](./development/verification.md) | 日志分区再阅读[日志数据生命周期](./architecture/log-lifecycle.md) |
| 配置、部署或多实例 | [环境与配置](./development/configuration.md)、[部署与多实例架构](./architecture/deployment.md) | 涉及内建监控时阅读[内建监控架构](./architecture/monitoring.md) |

## 当前架构

### 核心架构

- [架构总览](./architecture/overview.md)
- [开发平台与业务对象](./architecture/development-platform.md)
- [后端架构](./architecture/backend.md)
- [前端架构](./architecture/frontend.md)
- [前端页面注册约定](./architecture/page-registration-convention.md)
- [单据状态架构](./architecture/bill-status.md)

### 安全与访问控制

- [安全架构](./architecture/security.md)
- [登录保护架构](./architecture/login-protection.md)
- [功能、菜单与权限模型](./architecture/feature-and-permission.md)
- [数据脱敏架构](./architecture/data-masking.md)
- [数据权限设计](./architecture/data-permission.md)

### 运行与部署

- [部署与多实例架构](./architecture/deployment.md)
- [日志数据生命周期](./architecture/log-lifecycle.md)
- [内建监控架构](./architecture/monitoring.md)

`architecture/` 只描述当前已经生效的设计和边界，不记录实施计划或历史进度。

## 开发规范

- [统一规范浏览首页](./design-entry.md)
- [后端规范](./backend/README.md)
- [移动端规范](./mobile/README.md)
- [协作与质量](./development/collaboration.md)

### 前端设计

- [前端设计规范](./design/README.md)
- [组件适配与升级边界](./design/adaptation-boundaries.md)
- [设计基础](./design/foundations.md)、[桌面设计](./design/desktop.md)
- [移动端规范](./mobile/README.md)、[图表规范](./design/charts.md)
- [开发与验收入口](./design/implementation.md)、[页面示例](./design/examples.md)、[图表示例](./design/chart-examples.md)
- [独立浏览入口与维护](./development/design-docs-site.md)

`design/` 维护前端设计契约与通用示例；移动端正文归 `mobile/`。未采纳的设计选择集中于设计提案，不在架构、指南和 AGENTS 中复制。

### 环境与质量

- [环境与配置](./development/configuration.md)
- [生产密钥生成与部署](./development/production-keys.md)
- [质量验证](./development/verification.md)
- [数据库开发](./development/database.md)

### 模块开发

- [模块开发指南](./development/module-development-guide.md)
- [新增与裁剪可选领域](./development/remove-demo.md)
- [前端页面指南](./development/frontend-page-guide.md)
- [模块样板目录](./development/module-pattern-catalog.md)
- [新增业务聚合检查清单](./development/business-aggregate-checklist.md)

## 平台功能与可选领域

平台内置功能文档按照 `docs/platform/{应用}/{模块}.md` 组织，涵盖前后端业务语义和交互；可选领域文档随模块放在 `smart-manage-server/domains/{领域}/docs/{应用}/`。平台底层机制及跨领域约束仍归 `docs/architecture/`。文档路径简化不改变代码中的 `sm.domain.sys` 或前端 `domain/sys`；文件名可以采用可读的连字符形式。

领域文档只维护需要跨实现长期保留的业务事实，包括模块职责、聚合边界、状态与不变量、关键交互、事务与并发语义、稳定集成标识以及安全和对象级授权边界。以下内容不在领域文档中重复维护：

- Flyway 版本、迁移文件名、建表过程和当前基线组成。数据库规则统一引用[数据库开发](./development/database.md)，实际结构以各模块 `src/main/resources/db/{领域}/migration` 为准。
- 权限码、权限前缀及权限与接口的逐项清单；权限事实以代码中的权限常量、Controller 注解和数据库内置目录为准，并由质量门禁校验；
- 可以直接从 Controller、路由注册、实体或配置读取的完整接口、表字段和配置项清单；只有构成稳定跨模块契约的标识才保留；
- 实施进度、临时兼容过程和移除脚本；未来工作进入路线图或提案，历史过程通过 Git 历史和 Issue 追溯。

领域文档仍应说明“哪些主体在什么业务条件下可以执行什么动作”等稳定授权语义，但不复制具体权限码。模块涉及高风险能力时，还应保留管理员身份复核、对象级授权和默认拒绝等安全边界。

桌面管理端的技术基线、页面形态和页签规则只适用于 `smart-manage-web`。手机浏览器和小程序遵循[移动端规范](./mobile/README.md)，具体运行方案按客户端明确，不把选型讨论写成当前架构。

模块文档不要求与运行时 Feature 一一对应。新增或修改领域文档时，应按上述边界审查，避免复制由代码、迁移或配置维护的易变清单。

### 平台内置功能（系统领域 sys）

基础应用（base）：

- [附件与对象存储](./platform/base/attachment.md)
- [基础资料](./platform/base/basic-data.md)
- [编号规则](./platform/base/numbering.md)
- [组织管理](./platform/base/organization.md)
- [首页快速发起](./platform/base/home-quick-launch.md)
- [角色管理](./platform/base/role.md)
- [系统参数](./platform/base/system-parameter.md)
- [界面配置](./platform/base/ui-config.md)
- [箴言管理](./platform/base/motto.md)
- [用户管理](./platform/base/user.md)
- [弱口令管理与密码策略](./platform/base/weak-password.md)

监控应用（monitor）：

- [缓存监控](./platform/monitor/cache-and-redis.md)
- [系统监控日志](./platform/monitor/logs.md)
- [运行监控](./platform/monitor/runtime-monitoring.md)
- [脚本控制台](./platform/monitor/script-console.md)
- [慢 SQL 监控](./platform/monitor/slow-sql-monitoring.md)
- [SQL 控制台](./platform/monitor/sql-console.md)
- [线程诊断](./platform/monitor/thread-diagnostics.md)
- [监控告警](./platform/monitor/alerting.md)

调度应用（scheduler）：

- [任务调度](./platform/scheduler/job.md)
- [集群单例常驻任务与接入](./platform/scheduler/singleton.md)

消息应用（message）：

- [邮件](./platform/message/email.md)
- [站内消息](./platform/message/inbox.md)

开放平台（openapi）

- [OpenAPI 管理与接入协议](./platform/openapi/openapi-platform.md)

开发平台（development）

- [应用开发工作台、功能分组与直接关联](./platform/development/app-workspace.md)
- [业务模板与单据复制](./platform/development/bill-templates.md)
- [应用复制与协同发布](./platform/development/application-release.md)
- [按人员和任务检查投用条件](./platform/development/readiness.md)
- [统计报表与应用首页](./platform/development/report.md)
- [单据和报表打印](./platform/development/bill-print.md)
- [函数与公式](./platform/development/formula.md)
- [单据设计器与业务单据运行](./platform/development/bill-design.md)
- [业务对象字段权限](./platform/development/field-access.md)
- [业务数据导入导出](./platform/development/bill-exchange.md)
- [应用资料初始化](./platform/development/app-workspace.md#资料初始化)
- [单据操作、界面事件与授权](./platform/development/bill-actions.md)
- [业务基础资料、分类与引用](./platform/development/master-data.md)
- [业务对象目录与跨单据操作](./platform/development/bill-object.md)
- [单据转换、试算、下推与反写](./platform/development/bill-conversion.md)
- [应用方案、跨环境安装与升级](./platform/development/app-solution.md)

### 演示领域（demo）

采购应用（procurement）：

- [采购申请](../smart-manage-server/domains/demo/docs/procurement/purchase-requisition.md)
- [采购订单与分批入库](../smart-manage-server/domains/demo/docs/procurement/purchase-chain.md)

办公应用（office）

- [请假申请](../smart-manage-server/domains/demo/docs/office/leave.md)
- [可导入的差旅单据样板](../smart-manage-server/domains/demo/docs/office/bill-examples.md)

设备维修应用（repair）

- [从空应用配置设备报修、审批派工和维修费用统计](../smart-manage-server/domains/demo/docs/repair/repair.md)

### 工作流领域（workflow）

- [流程设计与流程管理](../smart-manage-server/domains/workflow/docs/process/design.md)
- [审批、流转与运行管理](../smart-manage-server/domains/workflow/docs/process/runtime.md)
- [业务接入、业务服务与消息](../smart-manage-server/domains/workflow/docs/process/integration.md)

## 计划与提案

- [项目路线图](./roadmap.md)

`roadmap.md` 只记录已批准但尚未完成的项目级事项。`proposals/` 保留方案背景与后续设想，不作为生效规则；已采纳约束以对应架构、设计、开发和领域文档为准。

- [Excel 导入导出方案背景与后续边界](./proposals/excel-import-export.md)
- [业务对象元数据与单据设计器的设计背景](./proposals/business-object-model.md)
- [单据转换规则设计器与试算的设计背景](./proposals/bill-conversion.md)
- [4M 基础资料引用、跨实体联动与列表查询提案](./proposals/reference-and-linkage.md)
- [4N 完整应用样板与跨环境交付验证提案](./proposals/application-delivery-validation.md)
- [4O–4Q 采购业务链、操作服务与报表打印提案](./proposals/procurement-business-chain.md)
- [4R 完整应用制作、跨环境升级与投用验收提案](./proposals/application-delivery-readiness.md)
- [缓存管理的设计取舍](./proposals/cache-management.md)
- [待议设计建议](./proposals/frontend-design-spec/README.md)
