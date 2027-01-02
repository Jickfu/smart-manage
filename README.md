# Smart Manage

Smart Manage 是一个基于 Spring Boot 4、React 19 和 Ant Design
构建的企业级中后台系统底座。项目围绕多应用工作台、组织权限、系统配置、消息服务、任务调度与运行监控等通用能力展开，为企业管理应用提供统一、可扩展的基础能力。

## 界面预览

| 登录界面                                                 | 系统首页                                                       |
|----------------------------------------------------------|----------------------------------------------------------------|
| ![Smart Manage 登录界面](./docs/images/readme/login.png) | ![Smart Manage 系统首页](./docs/images/readme/system-home.png) |

| 应用总览                                                        | 系统管理应用首页                                                     |
|-----------------------------------------------------------------|----------------------------------------------------------------------|
| ![Smart Manage 应用总览](./docs/images/readme/applications.png) | ![系统管理应用首页](./docs/images/readme/system-management-home.png) |

| 用户列表                                            | 用户编辑                                            |
|-----------------------------------------------------|-----------------------------------------------------|
| ![用户管理列表](./docs/images/readme/user-list.png) | ![用户编辑界面](./docs/images/readme/user-edit.png) |

## 核心功能

- **[开发平台](docs/architecture/development-platform.md)** 支持代码模块与可视化设计并存。可创建应用、设计单据与基础资料、配置单据转换、编排报表与首页，并通过应用方案跨环境交付。
- **统一工作台**：提供系统首页、应用入口、应用级首页、快捷发起、多应用页签和内容页签，支持列表、新增、编辑、查看等页面在同一工作区内协作。
- **组织与用户**：维护组织树、用户及任职关系，支持账号启停、密码重置、角色分配、用户导入和受控的代登录能力。
- **角色与权限**：以功能、菜单和后端权限为边界配置角色授权，并支持组织范围和对象级数据权限。
- **基础资料与平台配置**：覆盖基础资料、编码规则、应用、菜单、功能、权限、界面配置、系统参数、附件与存储配置等平台能力。
- **消息与邮件**：提供站内消息收件箱、全站消息发布、邮件账号管理、管理员投递和发送记录查询。
- **任务调度**：管理定时任务定义、启停与触发，并跟踪执行实例、结果和错误信息。
- **运行监控与审计**：覆盖运行指标、缓存与 Redis、慢 SQL、线程诊断、登录日志、操作日志、告警，以及受权限保护的脚本和 SQL 运维入口。
- **模块化扩展**：通过统一的列表、编辑、分配、引用选择、附件和数据交换能力支撑业务模块扩展，同时保持领域状态与业务规则的独立边界。
- **数据交换与开放能力**：提供通用导入、导出与结果制品处理，并通过 OpenAPI 应用和请求签名支持受控的系统集成。

## 架构特点

- 前后端分离，后端按业务领域组织模块，前端采用应用工作台与白名单页面注册机制。
- 功能、菜单、页面和权限使用稳定业务键关联，前端权限负责交互控制，后端始终作为最终鉴权边界。
- 平台和代码模块的固定结构及必要初始化数据由各模块的 Flyway 迁移管理。设计单据与业务基础资料的业务表由发布器按已确认的设计创建和升级，详见[数据库开发](docs/development/database.md)。
- 通用列表、编辑、分配、引用选择、附件和数据交换能力沉淀为共享页面框架，业务模块保留自身状态与规则。
- 使用自动化测试、架构测试、静态检查和真实 PostgreSQL 验证保护模块边界、权限、事务与迁移行为。

## 技术栈

| 层级 | 技术 |
| --- | --- |
| 后端 | Java 21、Spring Boot 4、MyBatis-Plus、PostgreSQL、Redis、Sa-Token、Flyway、Druid |
| 前端 | React 19、TypeScript、Vite、Ant Design 6、TanStack Query、Zustand |

## 项目结构

- 后端从 [`smart-manage-server/pom.xml`](./smart-manage-server/pom.xml) 导入 Maven 工程，`app` 是唯一启动模块。
- 桌面管理端在 `smart-manage-web` 目录安装依赖、启动和构建，命令见 [package.json](./smart-manage-web/package.json)。
- [仓库目录与职责](./docs/architecture/overview.md#代码组织)说明平台、可选领域、文档工具、部署示例和验证脚本的位置。

## 快速开始

### 环境要求

- JDK 21
- Maven 3.9+
- Node.js 22.x（至少 22.13.0）或 24 及以上版本
- pnpm 11.17.0（与工程的 `packageManager` 一致）
- PowerShell 7+（运行仓库验证脚本、在 Windows 生成部署密钥时使用，命令为 `pwsh`）
- PostgreSQL 16+
- Redis

### 1. 准备数据库和 Redis

```sql
CREATE DATABASE smart_manage;
```

默认 `dev` 配置连接本机 `smart_manage` 数据库和需要认证的 Redis。启动前按[本机开发](./docs/development/configuration.md#本机开发)核对数据库连接，以及 Spring Data Redis、JetCache 两处的地址、认证和库号。

### 2. 启动后端

以下命令在仓库根目录执行。

```bash
mvn -f smart-manage-server/pom.xml package
java -jar smart-manage-server/app/target/smart-manage-server.jar
```

后端默认地址为 `http://localhost:8080/smart-manage-api`，同时提供以下接口文档：

- Swagger UI：`http://localhost:8080/smart-manage-api/swagger-ui.html`
- Scalar：`http://localhost:8080/smart-manage-api/scalar`

### 3. 启动前端

```bash
cd smart-manage-web
pnpm install --frozen-lockfile
pnpm dev
```

前端默认地址为 `http://localhost:8000`，开发服务器会将 `/smart-manage-api` 代理到后端。

自定义 API 前缀时，通过后端 `server.servlet.context-path` 和前端 `VITE_API_BASE_PATH` 配置，部署侧同步代理与内部地址；详见 [修改 API context path](./docs/development/configuration.md#修改-api-context-path)。

首次启动后，按[管理员首次初始化](./docs/development/configuration.md#管理员首次初始化)领取 `administrator` 的临时密码并完成首次登录。

## 可选演示领域

`demo` 是可替换的业务样板集合。采购申请演示普通主从单据，[请假申请](smart-manage-server/domains/demo/docs/office/leave.md)演示必审单据。业务制度与财务处理由接入项目自行定义。默认构建装配仓库中存在的全部领域。仅验证平台时，后端使用 `-Pplatform-only`，前端显式设置 `SMART_MANAGE_DOMAINS=sys`。

后端默认执行 DEMO 独立迁移，创建业务结构、必要目录，并通过 V3 自动添加领导层、财务部、销售部三个演示部门；目前不插入采购演示单据。`platform-only` 不创建这些部门，删除 Demo 源码不会撤销已写入的数据。前端应用首页与业务页面分别懒加载，仍一次构建、统一部署。

衍生项目可按[新增与裁剪可选领域](docs/development/remove-demo.md)接入自有领域或移除 Demo，无需修改 CI。删除源码不会卸载已有数据库中的表或数据。

## 可选工作流领域

`workflow` 为业务模块提供可配置的审批能力，可独立于演示领域装配。管理员先在[流程设计与管理](smart-manage-server/domains/workflow/docs/process/design.md)选择单据、设计并发布流程，再设置适用组织、条件和优先级并启用。办理人从消息中心进入[审批任务](smart-manage-server/domains/workflow/docs/process/runtime.md)。

没有安装工作流或没有可用方案时，必审单据可暂存，提交会提示原因。未接入工作流的单据沿用原有逻辑。新业务的字段、状态及动作由业务方显式声明，详见[业务接入说明](smart-manage-server/domains/workflow/docs/process/integration.md)。

## 质量验证

后端测试：

```bash
mvn -f smart-manage-server/pom.xml test
```

前端检查：

```bash
cd smart-manage-web
pnpm lint
pnpm format:check
pnpm test
pnpm build
```

以上命令是代码修改的快速验证入口。按改动类型执行的完整门槛、组件注册表检查及真实 PostgreSQL
验证见[质量验证](./docs/development/verification.md#按改动类型选择验证)。纯文档修改不要求执行前后端构建和测试。

## 文档导航

- [文档总览](./docs/README.md)
- [架构概览](./docs/architecture/overview.md)
- [前端设计规范](./docs/design/README.md)
- [设计规范浏览入口](./tools/design-docs/README.md)
- [模块开发指南](./docs/development/module-development-guide.md)
- [开发与贡献](./CONTRIBUTING.md)
- [项目路线图](./docs/roadmap.md)

AI 编码代理还必须遵循根目录及对应子项目中的 `AGENTS.md`。

## 安全说明

- 开发配置中的默认密码和密钥均为公开配置，不得用于生产环境。
- 部署前按[生产环境配置](./docs/development/configuration.md#生产环境)显式激活 `prod`，通过受控文件导入或环境变量提供敏感配置。密钥生成、接入和备份见[生产密钥生成与部署](./docs/development/production-keys.md)。
- 前端权限只控制界面能力，后端始终是最终鉴权边界。
- SQL、脚本、诊断和代登录等高风险能力还会校验对应权限或超级管理员身份。

## 许可证

本项目基于 [Apache License 2.0](./LICENSE) 开源。第三方依赖信息见[第三方软件说明](./THIRD_PARTY_NOTICES.md)。
