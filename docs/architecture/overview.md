# 架构总览

## 项目定位

Smart Manage 是可二次开发的企业中后台底座，采用按领域、应用和模块组织的模块化单体。系统管理提供平台业务能力，业务领域按需装配。[开发平台](./development-platform.md)让代码模块与可视化设计的业务对象在同一工作台协作。演示领域提供可移除的采购、请假、差旅和设备维修样板。当前交付包含后端和桌面管理端，其他客户端尚未实现。

新增设计保持最小充分范围，不为理论复用建立没有真实使用方的抽象。废弃实现不保留冗余兼容分支。已发布接口变更须明确影响，数据库遵守[发布与升级规则](../development/database.md#正式发布与升级规则)。尚未完成的项目级事项见[路线图](../roadmap.md)。

## 代码组织

```text
smart-manage/
├── smart-manage-server/       # 后端 Maven 工程
│   ├── pom.xml                # 父 POM，默认装配平台及当前全部业务领域
│   ├── app/                   # 唯一启动模块、运行配置与可执行 JAR
│   ├── platform/              # 系统内核、基础设施、系统管理领域与平台迁移
│   └── domains/               # 领域聚合模块，各可选领域自带代码、迁移和文档
├── smart-manage-web/          # 桌面管理端，构建时选择领域
│   ├── src/domain/            # common 公共组件与框架、sys 系统管理、各可选领域
│   ├── public/                # 静态资源
│   └── scripts/               # 注册表生成与前端专项检查
├── docs/                      # 架构、开发与设计规范、平台功能文档和提案
├── tools/design-docs/         # 独立开发规范站，直接读取仓库文档
├── deploy/nginx/              # Nginx 部署示例
├── scripts/                   # 仓库约定、空库验证、构建产物检查与部署密钥生成
├── .github/workflows/         # GitHub Actions 质量门禁
└── .agents/skills/            # 项目级模块开发指南入口
```

各目录的开发要求见[协作与质量](../development/collaboration.md)。新增或移除可选领域时，按[领域装配清单](../development/remove-demo.md)同步调整两端及文档入口。

后端业务按 `sm.domain.{领域}.{应用}.{模块}` 组织，前端业务按 `src/domain/{领域}/{应用}/{模块}` 组织。模块是应用内最小的内聚能力边界，可以是业务聚合、主数据、配置、查询记录或监控能力；它通常对应一个 Feature 或业务聚合，但不强制与 Feature 一一对应。非系统内核业务集中在独立领域，系统内核禁止反向依赖可选业务领域。

后端顶层语义固定为 Infrastructure、System、Domain：Infrastructure 承担第三方技术与外部设施适配；System 承担跨所有领域共享且不具有独立业务生命周期的系统内核能力；Domain 承担具有独立业务语义和生命周期的模块，其中 `sm.domain.sys`（系统管理）与 `sm.domain.demo`（演示）是同级领域。依赖方向为 `domain -> system -> infrastructure`，跨领域只允许显式稳定 Contract。

跨领域 Contract 不在创建 Domain 时预先设计。只有真实业务首次需要跨领域协作时，才由能力提供方根据当前用例提取最小稳定 Contract；调用方依赖该 Contract，不穿透目标领域内部实现。项目遵循“先实现领域，后发现协作，再提取 Contract”。

## 已生效的架构结论

| 事项 | 当前结论 |
| --- | --- |
| 总体架构 | 保留领域模块化单体，不额外拆分 Application、Domain、Infrastructure 层 |
| 事务边界 | 公开 Service 负责查询和命令入口，包级 TxService 负责事务写入 |
| 数据库 | 各模块的固定结构与必要初始化数据由 Flyway 管理。设计单据和业务基础资料的业务表由[单据发布器](../development/database.md#单据发布器的管理边界)管理 |
| 并发控制 | 代码聚合使用 `version` 和 MyBatis-Plus 乐观锁。设计单据的[聚合写入](./backend.md#设计器定义的业务单据)校验单头版本和状态 |
| 接口基础设施 | 统一响应、全局异常、权限注解、操作日志和 Trace ID |
| 权限 | 功能权限使用权限码，高风险能力额外校验 `administrator`；数据权限按独立规范演进 |
| 功能目录 | `Feature` 关联页面、菜单和权限。代码内置功能的身份由迁移维护，设计单据、资料与报表通过[发布登记](./feature-and-permission.md#设计器发布的功能)接入 |
| 对象映射 | 纯字段映射使用模块内 MapStruct Converter，业务组装留在 Service |
| 前端状态 | TanStack Query 管理服务端状态，Zustand 管理跨页面客户端状态，Form 管理编辑状态 |
| 页面架构 | 组件注册白名单、ERP 双页签和通用列表/编辑/自定义页面 |
| 部署架构 | 单实例可使用持久化 Local 存储；多实例共享 PostgreSQL、Redis、S3/FTP 文件存储和 Quartz JDBC 集群状态 |
| 业务样板 | 采购申请和请假申请展示代码模块接入，差旅和设备维修展示[通过设计定义组合应用](./development-platform.md#业务样板) |

## 请求与页面主链路

浏览器请求由 CORS 和 `SaServletFilter` 处理请求边界：非安全方法校验 Origin，受保护请求依次校验登录、凭据代际和 CSRF。进入 MVC 后，`SaInterceptor` 执行注解鉴权，`TraceIdInterceptor` 建立请求诊断上下文；Controller 调用公开 Service，高风险入口另做管理员身份复核，业务命令由 `BizLogAspect` 审计，事务写入交给 TxService 和 Mapper。具体例外与失败语义见[安全架构](./security.md)。

`/openapi/**` 使用独立安全过滤器验证签名、加密、应用授权与代理身份，再进入业务链路，不复用浏览器 Cookie/CSRF 认证。处理顺序见[OpenAPI 协议](../platform/openapi/openapi-platform.md#处理顺序)。

桌面管理端页面遵循三层边界：

```text
页面壳层：布局、加载、错误、权限、按钮区
基础组件：字段、过滤器、表格、引用选择器
领域页面：状态流转、Mutation、明细聚合、业务命令
```

## 质量策略

测试采用风险驱动策略，优先保护架构边界、安全逻辑、状态流转、事务、并发、外部存储补偿和关键前端生命周期。不设置机械覆盖率目标，不为 Getter、Setter、普通 CRUD、简单 Converter 或框架生成代码增加低价值测试。

详细规则：

- [后端架构](./backend.md)
- [部署与多实例架构](./deployment.md)
- [前端架构](./frontend.md)
- [安全架构](./security.md)
- [功能、菜单与权限模型](./feature-and-permission.md)
- [质量验证](../development/verification.md)
- [日志数据生命周期](./log-lifecycle.md)
- [新增业务聚合检查清单](../development/business-aggregate-checklist.md)
