# AGENTS.md

本文件定义全仓库通用的强制协作规则。修改后端或前端时，还必须阅读对应子项目中的 `AGENTS.md`。

## 通用规则

- 使用简体中文沟通，代码标识符遵循项目既有语言习惯。
- 实现前必须确认需求边界、现有设计和可验证的完成标准。
- 能从代码、配置、迁移或现有文档确认的问题应先自行核实。
- 先通过现有代码、文档和用户已明确的要求消除疑问；仍存在影响架构方向、数据安全、外部状态或产品行为的实质性决策时，必须询问用户。已明确授权的范围无需重复确认。
- 已授权的实施任务应持续完成相关实现与验证；本次改动造成的失败应修复并复验，遇到需要用户决策或无法解决的环境阻塞时说明。
- 改动保持最小充分范围，不擅自扩展功能、重构无关代码或增加未经需求验证的抽象。
- 发现无关问题时只记录或说明，不得顺手修改。
- 不兼容已废弃实现，不增加掩盖问题的冗余兜底；已发布接口和数据库的变更仍须明确影响与迁移路径，遵守数据库发布规则。
- 关键代码、特殊处理和不直观的业务约束必须给出简体中文注释。
- 禁止单字母变量名。
- 复杂任务先制定计划，并在实施过程中维护进度。

## 架构与质量

- 改动必须满足生效架构约束和与风险匹配的质量门禁，不得通过放宽规则掩盖失败。
- 当前生效的架构、开发和验证规则以本文件“文档路由”指向的权威文档为唯一规则来源，包含所属领域内的模块文档；`AGENTS.md` 不复制其具体条款。代码与测试用于核实实现现状，差异处理遵守[文档导航](./docs/README.md#按任务阅读)。
- 实现前必须按任务路由阅读对应权威文档，并按[质量验证](./docs/development/verification.md)执行与风险匹配的验证。
- 新增或显著扩展业务模块必须先使用[模块开发指南](./docs/development/module-development-guide.md)完成模块分类、样板选择、边界设计和验收基线；新增业务聚合还必须使用[业务聚合检查清单](./docs/development/business-aggregate-checklist.md)。
- 使用支持仓库 skills 的开发代理时，新增或显著扩展业务模块应调用 `$smart-manage-module`；skill 只编排流程，仓库文档和当前代码仍是事实来源。
- 适合机械判断的项目约束必须通过测试或 `scripts/verify-module-conventions.ps1` 校验，不得只依赖人工记忆或提示词。

## 安全与工具

- 禁止把数据库密码、令牌、私钥或其他敏感凭据写入代码、文档、提交记录或最终回复。
- 查询数据库实际状态可以用于排障和核实迁移结果，但不能替代 Flyway 迁移。

## 文档路由

按下表读取必要总则及本次涉及的章节，跨层或系统性变更再扩大阅读范围。已加载且未变化的规则无需重复读取。小范围修复、纯重命名或不改变模块边界的局部调整无需完整模块流程。

列表与编辑页、后端模块扩展、移动查询页规划的阅读顺序见[代表任务路径](./docs/development/collaboration.md#代表任务路径)。该入口只导航，不替代对应权威正文。

| 任务 | 必读文档 |
| --- | --- |
| 平台定位、项目审查或共用能力提取 | [项目定位](./docs/architecture/overview.md#项目定位)、[审查与复核](./docs/development/collaboration.md#审查与复核)，涉及跨领域调用再读[跨领域协作原则](./docs/architecture/backend.md#跨领域协作原则) |
| 统一规范导航或协作流程 | `docs/design-entry.md`、`docs/development/collaboration.md` |
| 跨端规划 | 按涉及的端选择 `docs/backend/README.md`、`docs/design/README.md`、`docs/mobile/README.md`，再按实际任务阅读权威正文 |
| 后端代码 | 所属模块 `AGENTS.md`、`smart-manage-server/platform/AGENTS.md`、`docs/architecture/backend.md` |
| 桌面管理端代码（`smart-manage-web`） | `smart-manage-web/AGENTS.md`、`docs/architecture/frontend.md` |
| 前端视觉、组件适配或设计规范 | `docs/design/README.md`、`docs/design/adaptation-boundaries.md`，再按平台阅读对应章节 |
| 手机浏览器、小程序的设计或客户端接入 | `docs/mobile/README.md`、`docs/design/adaptation-boundaries.md`，再按实际能力阅读安全、后端和质量文档 |
| 桌面管理端页面、布局或交互 | `docs/design/README.md`、`docs/development/frontend-page-guide.md` |
| 认证、权限或高风险能力 | `docs/architecture/security.md` |
| 数据脱敏、隐私字段或凭据清除 | `docs/architecture/data-masking.md`、`docs/architecture/security.md` |
| 功能目录、菜单、权限或页面注册 | `docs/architecture/feature-and-permission.md`、`docs/architecture/security.md` |
| 数据权限、组织范围或对象级访问 | `docs/architecture/data-permission.md` |
| 配置、部署或多实例 | `docs/development/configuration.md`、`docs/architecture/deployment.md` |
| 数据库或迁移 | `docs/development/database.md` |
| 业务单据状态 | `docs/architecture/bill-status.md`、所属业务领域文档 |
| 构建、测试或 CI | `docs/development/verification.md` |
| 新增或显著扩展业务模块 | `docs/development/module-development-guide.md`、`docs/development/module-pattern-catalog.md`、平台 `docs/platform/{应用}/` 或可选领域 `smart-manage-server/domains/{领域}/docs/{应用}/` 下对应模块文档 |
| 新增业务聚合 | 上述模块文档及 `docs/development/business-aggregate-checklist.md` |
| 具体业务模块 | 平台 `docs/platform/{应用}/` 或可选领域 `smart-manage-server/domains/{领域}/docs/{应用}/` 下对应模块文档 |

`docs/proposals/` 保留方案背景与后续设想，不作为生效规则；已采纳约束以对应架构、设计、开发和领域文档为准。
