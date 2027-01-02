# 后端架构

本文档是后端分层、依赖、接口、Service/事务、数据实现和技术边界的权威来源。具体业务状态与不变量归对应领域文档，验证命令归[质量验证](../development/verification.md)，本文档不重复维护。

## Java 代码格式

手写 Java 生产代码与测试代码使用仓库共享的 Spotless + Eclipse JDT 格式化规则，配置位于 [Eclipse 格式配置](../../smart-manage-server/config/java/eclipse-formatter.xml)。开发人员、Agent 和 CI 使用相同配置及父 POM 锁定的版本，不能以个人 IDEA 设置替代仓库结果；生成代码不纳入手工格式化。

- 使用 4 个空格缩进，续行缩进 8 个空格，不使用 Tab。
- 左大括号与声明或控制语句同行；`if`、`else`、`for`、`while`、`do` 的语句体必须使用大括号，单条语句同样适用。大括号要求由 [Checkstyle 规则](../../smart-manage-server/config/java/checkstyle.xml)校验，不假定格式化器会自动补齐。
- 变量名应表达实际含义。Checkstyle 在生产和测试代码中检查局部变量、方法和构造器参数、`catch` 参数及 Lambda 参数，禁止使用单字母名称。
- 代码、行注释、块注释和 Javadoc 的自动换行目标统一为 800 字符。它是格式化目标，不是不可拆分标识符、URL、字符串等内容的硬性长度上限；不通过截断或改变文本含义满足行宽。
- import 依次按 `java`、`javax`、`jakarta`、其他第三方、`sm`、静态 import 分组，组间空行、组内按字典序排列；禁止通配 import 和未使用的 import。
- 保留 Javadoc 多行结构，字段说明末尾不加句号等要求继续遵守[模型字段文档](#模型字段文档)。格式化不重排字段、构造器、方法或嵌套类型，不以格式统一为由修改业务逻辑。

IDEA 与 Agent 的接入方式、格式化命令和验收要求统一见[Java 格式化与 IDE 对齐](../development/verification.md#java-格式化与-ide-对齐)。

## Maven 交付边界

后端工程位于 `smart-manage-server`，其父 POM（`smart-manage-parent`）只负责统一依赖、插件和 reactor 构建，本身不可运行；`platform`（`smart-manage-platform`）交付 `sm.infrastructure`、`sm.system` 和 `sm.domain.sys`，为普通 JAR。`domains`（`smart-manage-domains`）聚合当前业务领域并作为唯一业务装配入口。`app`（`smart-manage-app`）是唯一可运行的组合根，只依赖平台与领域聚合模块，持有启动类、运行配置并产出可执行 JAR；上游默认名称为 `smart-manage-server.jar`，衍生项目可以直接修改 `app/pom.xml` 的 `finalName`。`smart-manage-server/domains/demo`（`smart-manage-domain-demo`）依赖平台，平台不得反向依赖它，也不保留采购专属声明。

默认启用 `domains/pom.xml` 的 `current-domains` profile，装配仓库当前全部业务领域；Maven `-Pplatform-only` 显式关闭该默认 profile，只保留平台。新增或移除领域只维护聚合模块中的 module 与 dependency，根 reactor 和 app 不感知具体领域。CI 不维护领域名称，并会分别验证默认装配和实际删除领域目录后的平台隔离装配。架构测试从发行 classpath 的迁移声明发现已装配领域并与代码包核对；领域专属测试随领域维护。普通 JAR 不包含 Boot 重打包布局，只有 app 执行 repackage；app 中禁止放置业务实现。

同一个 Maven 模块不取消逻辑边界：跨领域仍只通过提供方稳定 Contract，不能直接访问其他领域 Mapper、Entity 或 TxService。本次演示领域统一使用 `demo` 标识，包括 Java 包、权限码、Feature、API、表名和迁移历史表，不保留旧 `scm` 兼容入口；平台 Java 包和 HTTP context path 不变。

## 分层边界

- Java 根包为 `sm`。
- `sm.infrastructure`：第三方技术、外部设施和技术适配，例如 CORS、JSON、Redis、MyBatis-Plus、数据源与出站 HTTP 客户端配置。
- `sm.system`：不属于任何具体业务领域、供多个领域共享的 Smart Manage 系统内核能力，例如统一响应、异常体系、安全上下文、认证授权公共能力、DataScope Contract、通用事务辅助及稳定 SPI。
- `sm.domain.{领域}`：领域模块。
- `sm.domain.{领域}.{应用}`：领域内应用。
- `sm.domain.{领域}.{应用}.{模块}`：应用内最小的内聚能力模块，可以是业务聚合、主数据、配置、查询记录或监控能力。
- 领域或应用内的公共能力放在对应 `common` 包。

`sm.domain.sys` 是系统管理业务领域，与 `sm.domain.demo` 同级；用户、组织、角色、权限、菜单、应用、功能、调度、消息、基础资料和系统参数等具有完整业务生命周期的模块都保留在该领域。不得因名称中的 `sys` 将这些业务迁入 `sm.system`。

顶层依赖方向为 `domain -> system -> infrastructure`：Domain 可以依赖 System；System 可以依赖 Infrastructure；Infrastructure 不得依赖 System 或 Domain，System 不得依赖 Domain。Domain 不得任意依赖 Infrastructure，目前只开放 `sm.infrastructure.mapping.SmMapperConfig` 这一明确技术 Contract。

## 跨领域协作原则

本文中的 `A -> B` 表示 A 依赖 B。不同顶级 Domain 默认相互隔离，不允许直接依赖其他 Domain 的内部实现。`sm.domain.sys` 与其他顶级 Domain 适用完全相同的规则，不具有特殊的公共领域地位。

当真实业务首次产生跨领域协作需求时，由能力提供方基于该实际用例按需暴露最小稳定 Contract，调用方只能依赖目标 Domain 的 `contract` 包。Contract 是领域对外发布的稳定业务语言，不是 Service 的模型镜像或形式上的代理接口；可以包含公开接口、当前用例必要的 Command、Query、Reference、Result、稳定枚举和值对象，不使用面向 Controller 的 Form、VO，也不得暴露具体 Service、Mapper、Entity、TxService、持久化 Wrapper 或 MyBatis 类型。

```text
Domain A
    -> Domain B.contract
```

Smart Manage 遵循：**先实现领域，后发现协作，再提取 Contract。** Contract 由真实消费者和真实用例塑造，而不是由对未来需求的猜测产生。真实消费者可以位于当前仓库，也可以位于已经存在且用例可核实的独立扩展项目；不得仅因某能力未来可能复用而提前建设 Contract。没有真实跨领域消费者的 Domain 不需要 `contract` 包；同一顶级 Domain 内的应用和模块也不因潜在复用而提前升级为独立边界。

常驻循环和监听存在两个已核实的下游消费者，最小接入接口位于 `sm.domain.sys.scheduler.singleton.contract`，运行与管理语义见[集群单例任务](../platform/scheduler/singleton.md)。

当前附件和编号规则存在采购领域这一真实消费者，用户引用与状态校验也存在已核实的独立业务领域消费者，因此其最小跨领域接口和边界模型位于 `sm.domain.sys` 对应模块的 `contract` 包。消费者项目只用于证明用例，不反向成为 Smart Manage 的架构或业务事实来源。

已核实的独立业务项目需要发布业务定时任务，因此任务展示元数据注解 `SchedulerJobDefinition` 位于 `sm.domain.sys.scheduler.contract`。业务 Job 仅依赖该注解及 Quartz API，不依赖调度模块的内部 Job、Service 或 Mapper；任务发现和执行管理仍由调度领域拥有。

`sm.system` 中不属于任何业务领域的稳定系统机制可以由所有 Domain 直接依赖；`sm.domain.sys` 仍是系统管理业务领域，不因基础性或通用性获得跨领域直连 Service 的例外。提供方模块内部可以使用 Mapper、内部协作者或 Service；同一顶级 Domain 的其他应用需要领域内部能力时可以依赖职责明确的公开 Service，只需要已发布 Contract 的相同语义时优先使用 Contract；其他顶级 Domain 必须使用目标 Domain 的 Contract，禁止自行查询目标领域数据表、复制状态判断或维护目标领域数据缓存。

公开 `*Service` 按清晰、内聚的业务职责划分；同一模块可以有多个不同语义的公开 Service，例如用户管理、当前用户资料、认证和授权边界。不形成独立业务入口的技术协作者不得命名为 `*Service`，应按职责使用 `*Accessor`、`*Gateway` 等名称并尽量保持包级可见。`sm.system.storage` 只能通过 `FileStorageConfigProvider` 获取配置，不得依赖 `sm.domain.sys` 的实体或 Service。

DataScope 的角色配置、Entity、Mapper 和规则解析实现保留在 `sm.domain.sys.base.datascope`；跨领域消费的 `DataScope` 与 `DataScopeResolver` 位于 `sm.system.datascope`，由 `DataScopeService` 实现。业务领域只依赖该系统内核 Contract。

当前技术类归属如下：

| 原职责 | 正式位置 |
| --- | --- |
| CORS 配置与属性 | `sm.infrastructure.web` |
| Druid、MyBatis-Plus 配置 | `sm.infrastructure.persistence` |
| 平台／业务 Flyway 有序迁移策略 | `sm.infrastructure.persistence`，规则见[数据库开发](../development/database.md) |
| Redis 配置 | `sm.infrastructure.cache` |
| Jackson 配置与 Long 序列化 | `sm.infrastructure.json` |
| MapStruct 公共配置 | `sm.infrastructure.mapping` |
| 出站 HTTP 客户端配置 | `sm.infrastructure.http` |
| Quartz 与调度基础配置 | `sm.infrastructure.scheduler` |
| Sa-Token 配置、浏览器请求安全 | `sm.system.security` 子包 |
| 浏览器密码解密与服务端敏感配置加密机制 | `sm.system.security.crypto` |
| 当前安全主体与操作人上下文 | `sm.system.security.context` |
| 基础实体审计填充 | `sm.system.persistence.audit` |

## 接口基础设施

JSON 接口返回 `Result<T>`，包含 `code`、`msg`、`data`、`traceId` 和 `feedbackLevel`；文件下载仍返回文件流。成功使用 `Result.success(data)`，异常由 `GlobalExceptionHandler` 统一转换。

`code=0` 表示成功，此时 `feedbackLevel=null`；失败使用非零业务码，`feedbackLevel` 为 `WARNING` 或 `ERROR`。客户端默认反馈强度由 `ResultEnum` 单一声明，不代表服务端日志级别，也不指定 Modal、Toast 或页面等 UI 形式。整数错误工厂同样按枚举取级别，未知非零码保守使用 `ERROR`，禁止用空码或成功码构造失败响应；自定义说明不改变级别。安全过滤器、异常转换与 OpenAPI 错误出口复用同一契约；序列化器失效时，安全过滤器使用不依赖序列化链、不含异常正文的静态系统失败 JSON，诊断 ID 可以为 null。已经提交的响应或底层 writer 失败不保证还能输出错误体。

HTTP 状态与业务响应码是独立维度；现有业务失败可以使用 HTTP 200 + 失败 Result 表达，不引入 category、retryable 或后端 UI 指令。协议与浏览器展示边界见[前端架构](./frontend.md)。

接口访问级别按注解判定：

- `@SaIgnore`：公开接口；
- `@SaCheckPermission`：权限接口；
- 无上述注解：由全局过滤器执行登录校验。

系统功能、菜单和权限的归属必须遵守[功能、菜单与权限模型](./feature-and-permission.md)。业务权限归属 `Feature`，应用级权限直接归属应用，二者互斥；页面菜单的入口权限须属于同一功能，分组菜单须使用同一应用的应用级权限。

Controller 中的 `@SaCheckPermission` 必须引用所属模块 `constant` 包内的权限常量，禁止直接书写权限码字符串。JSON 反序列化、ID 转换和持久化结果不得静默吞错。

分页入参继承 `PageForm`，分页结果使用 `PageData<T>`。Controller 只依赖公开 Service，禁止直接依赖 Mapper 或 TxService。

### 分页、筛选与排序

公共类型以 [PageForm](../../smart-manage-server/platform/src/main/java/sm/system/form/PageForm.java) 和 [PageData](../../smart-manage-server/platform/src/main/java/sm/system/response/PageData.java) 为准：页码从 1 开始；页码为空或小于 1 时按 1 处理；页大小默认 10，空值或小于 1 时按 10 处理，最大 100。桌面查询 Hook 默认请求 20 条，这是客户端选择，不改变服务端默认值；接口对接应显式传入实际分页参数。

`PageData.of(total, pageNum, pageSize, records)` 中 `total` 为记录总数，不是总页数；记录为空时返回数组 `[]`，不返回 null。Service 使用实际生效的分页参数构造结果，Controller 再包一层 `Result.success(...)`，不直接暴露 MyBatis 分页对象或重复嵌套 Result。公共分页对象只规范载荷，不执行数据库查询、权限或业务范围校验。

列表筛选与排序按实际查询方式复用 [ListQueryUtil](../../smart-manage-server/platform/src/main/java/sm/system/query/ListQueryUtil.java) 或 [ListSqlQuery](../../smart-manage-server/platform/src/main/java/sm/system/query/ListSqlQuery.java)。Service 注册稳定字段键、类型、允许操作符和排序能力，客户端字段不能直接变成 SQL 列名或表达式。联表使用的 SQL 列或表达式来自服务端常量白名单，不能从用户输入拼接；这与禁止任意裸字段查询的要求不冲突。

`PageForm` 提供 `filters`、`sortField`、`sortOrder`，快速搜索及树范围等业务参数由所属 Form 显式定义。注册筛选能力不自动建立功能权限或数据范围，条件最终必须与授权范围共同应用。无排序字段时由领域查询提供适合任务的默认顺序。联表解析器拒绝未注册字段、不支持的操作符和非法排序方向。相对日期遵守下文业务时间约定。

文本列的包含、不包含、开头和结尾按字面匹配，反斜线、百分号和下划线不提供通配语法。仅在绑定 LIKE 参数时转义，等值条件和内存比较保留原值。

### 异常与响应出口

领域失败抛出语义明确的 `BizException`，由 [GlobalExceptionHandler](../../smart-manage-server/platform/src/main/java/sm/system/exception/GlobalExceptionHandler.java) 及 [ExceptionResultResolver](../../smart-manage-server/platform/src/main/java/sm/system/exception/ExceptionResultResolver.java) 统一转换；不在每个 Controller 捕获所有异常再返回成功空值，也不由各模块另建错误级别或 HTTP 状态映射。过滤器及文件流出口按各自协议处理，不能假定所有失败都能重新写 JSON。

业务自定义说明必须可安全展示，不携带 SQL、堆栈、连接信息或凭据。未知系统异常保留服务端诊断，客户端使用统一安全说明；`traceId` 用于关联排障，不是成功凭证或业务幂等键。具体反馈展示继续由客户端协议决定。

## Service 与事务

公开 `*Service` 是其所属业务职责的入口，负责该职责内的查询、业务命令、权限补充校验、操作日志入口和业务组装。同一模块的多个公开 Service 必须保持边界明确，禁止出现职责重叠或为绕过内部边界而拆分的空壳 Service。

写操作委托给同目录、包级可见的 `*TxService`。TxService 是业务动作的事务边界所有者，使用类级 `@Transactional(rollbackFor = Exception.class)`，可以由同模块内不同职责的公开 Service 共享，Controller 和其他模块不能直接依赖它。事务内的存在性、唯一性和状态检查直接使用 Mapper，避免绕过事务边界调用 Service 缓存方法。

TxService 默认不得调用其他 TxService。多个写能力需要在同一事务组合时，应抽取同模块 package-private、无事务注解的 `*Writer`，由新的 TxService 统一协调；Writer 只承载可复用的持久化写入和事务内校验，不成为业务入口或事务 owner。跨模块组合不能直接暴露 Mapper 或 package-private Writer，由能力提供方发布最小事务参与 Contract；其实现本身不创建事务，并应在无活动事务时拒绝执行。只有业务明确要求独立提交和失败隔离时，才允许评审 `REQUIRES_NEW` 等嵌套事务边界，且必须先用 ADR 明确传播行为、失败语义和调用方可见结果；当前自动化契约仍禁止 TxService 互调。

资源不存在、状态非法、无权限、参数不合法或持久化结果异常时必须抛出明确异常，禁止用 `null` 或静默忽略表示失败。

TxService 的事务应通过 Spring 管理的代理入口调用；不要自行 `new` 实例或用同类自调用假定新事务生效。仅有注解和架构测试不能证明回滚、锁及并发行为；验证门槛见[质量验证](../development/verification.md#真实-postgresql-验证)。查询型扩展不为凑结构新增空 TxService 或 Writer；跨模块参与方的事务要求以实际 Contract 为准，不能因普通公开 Service 无事务就假定跨模块写入会自动加入调用方事务。

## 操作日志

`@BizLog` 只标注在公开 Service 的业务命令方法：

- 保存、提交、审核、删除、启停和高风险执行等命令需要记录；
- 列表、详情、选择和默认值查询不记录；
- Controller 和 TxService 禁止标注；
- 同一业务调用链只记录一次；
- 登录和退出使用独立认证日志。
- `@BizLog` 同时支持 HTTP 请求和定时任务等非 Web 调用。仅在当前上下文为 `ServletRequestAttributes` 时读取客户端 IP、User-Agent、URI 和 HTTP 方法；非 Web 调用的请求字段为空且不告警，操作人和成功/失败日志仍按相同规则记录。

日志不得记录令牌、密码、验证码、私钥、密钥或存储凭据。非业务异常仅记录类型，使用 Trace ID 关联排障。使用专用审计的执行命令通过 `BizLogOutcome` 提供结果和请求标识，通用日志不序列化其输入或返回正文。

## 映射与组装

模块内 `*Converter` 位于独立的 `converter` 包，使用 MapStruct 完成 Entity 到列表、选择、明细和基础详情 VO 的纯字段映射。Converter 不得依赖 Mapper、Service、缓存、安全上下文或外部资源。

需要查询、权限判断、默认值、状态规则、树结构或主从聚合的转换属于业务组装，保留在公开 Service 并使用 `assemble*` 命名。MyBatis 联表查询可以直接投影 VO。

## 数据与实现约定

### 持久化模型与查询投影

具有自身持久身份并提供新增、修改、删除或状态命令的业务对象，在所属模块 `model.entity` 中定义 `*Entity`，显式声明 `@TableName`、`@TableId(type = IdType.ASSIGN_ID)`；可修改聚合包含带 `@Version` 的版本字段。普通审计字段按实际表结构复用 `BaseEntity`，业务单据使用 `BaseBillEntity`，不得给没有这些字段的观察表强加继承。

Entity 表达持久化模型，Form 表达输入，VO 表达接口输出；不能以 record 改名、`Map<String,Object>` 或直接读写 VO 代替可维护对象的实体。稳定字段的管理详情与命令结果使用明确类型；真正动态的技术结果可以使用 Map，但须在对应能力文档定义字段来源及安全边界。

联表查询可直接投影 VO，统计、外部响应和局部不可变快照可以使用独立模型，不要求每张表、每条 SQL 或每个 Mapper 都创建 Entity/Converter。纯字段 Entity→VO 映射使用 MapStruct；直接 SQL 投影不为凑结构增加空 Converter。手写更新 SQL 必须显式包含版本条件、版本推进和受影响行数检查，`@Version` 不会自动保护手写 SQL。

装配级持久化模型测试读取 XML 并注册实际装配的 `@Mapper` 接口，覆盖真实 MyBatis XML 与注解映射：有 INSERT/UPDATE/DELETE 的 Mapper 所属模块必须拥有实体；实体具有显式表、主键和版本字段注解。该检查不从方法名称猜测写入，也不把 SELECT 投影当成写模块；它不能证明每张写表均已建模，也不检查 JDBC 原生 SQL，模块分类和事务行为仍需评审及相应测试。

### 设计器定义的业务单据

代码模块继续使用实体和 Mapper。设计器创建的业务表使用已发布的类型化实体、字段和存储描述。由 [BillTableStore](../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/service/BillTableStore.java) 通过受限 JDBC 适配器执行主从读写。仅此路径允许从发布描述解析物理标识符，并受[安装器约束](../development/database.md#单据发布器的管理边界)。服务端核对完整字段集合、值类型、引用和行归属，头版本及状态保护聚合写入。安装器目录、定义草稿等固定结构仍按平台管理。

插件按受信任代码声明的契约注册，设计定义按键绑定。授权、状态和最终字段校验由操作宿主执行，不能被插件跳过。业务表单不接收 Java 类名、SQL 或任意埋入的脚本。详见[单据设计器](../platform/development/bill-design.md)。

### 跨单据业务操作

[业务对象目录](../platform/development/bill-object.md)把显式登记的代码单据和已经发布的设计映射为同一份业务结构。跨单据调用依赖 `BillObjectGateway`，在调用方事务内按对象键和定义版本查询、读取或创建草稿。代码单据由所属模块提供 `CodeBillOperations` 并调用本模块写入逻辑，设计单据与运行页共用发布版本、引用校验、操作插件和聚合写入。平台不依赖可选领域实现，调用方不访问目标模块的 Mapper 或物理表。

[应用方案](../platform/development/app-solution.md)通过 `BillDelivery`、`ConversionDelivery` 和 `ReportDelivery` 组合单据、业务基础资料、转换规则、报表与应用首页。方案模块负责版本制品、资源归属、依赖顺序、整包事务和执行记录。含流程包通过可选的 `WorkflowDelivery` 和 `WorkflowReview` 核对来源版本、目标映射、组织任职和方案匹配。目标审核候选独立于安装基线，核准事务只更新候选，不能写入流程定义、授权或适用方案。正式安装在规则和单据锁之后，通过可选的 `WorkflowInstallation` 依次锁定业务、流程及审核依赖，持锁重建核准计划，再按正式单据和转换目录发布与切换。人员、组织、角色及任职关系由 `OrganizationMemberReader` 在此短事务内持有共享表锁，遇并发维护立即退出，覆盖新增人员和下级组织。流程的保存、删除和发布与安装共用流程编码锁。适用方案维护、执行授权和业务提交与安装共用业务锁，提交之间允许并发。参与模块复用各自的发布器，提供只读计划和事务内安装。业务表、目录和规则的写入遵守各自原有的校验和加锁顺序。

[单据转换](../platform/development/bill-conversion.md)按稳定字段标识编译映射，发布快照与编辑草稿分开存储。试算在两个短事务之间执行纯计算。由目标实现 `prepareDraft`，与正式创建共用权限、引用和写前校验，准备阶段不取号、不写业务数据。

手工下推由 `BillPushService` 编排，转换计算不持有数据行锁，`BillPushTxService` 二次核对权限和快照后在同一事务内创建目标、登记请求及关联、执行累计反写。目标提供方返回临时行标识与持久化行 ID 的对应关系。既有单据的保存、提交和删除通过 `BillMutationListener` 同步维护关联与贡献值。设计器单据的受限反写由 `BillWriteback` 按当前定义、权限及数据范围执行，不允许转换模块直接读写设计器业务表。

设计单据通过 `WorkflowBusinessCatalog` 按发布版本注册流程业务，通过 `BillWorkflowServices` 暴露源单私有的已发布转换服务。流程领域只解释业务服务声明和参数，单据提供方核对审批轮次、申请人和组织，转换模块按绑定规则调用与手工下推共用的 `PushExecution`。自动节点使用工作流已有的事务，目标草稿、下推记录、反写、返回变量及节点推进同成同败。发布规则不区分手工或自动调用方。

业务对象引用使用稳定对象键和显式声明的单头属性。平台在发布时核对目标契约，在运行时按当前身份批量获取授权投影。代码单据通过 `CodeBillReferences`、代码资料通过 `CodeMasterDataProvider` [公开引用能力](../platform/development/bill-object.md#开放为引用目标)，所属模块负责范围和字段映射。候选过滤、列表回显与属性查询、单头及同行字段携带、写入校验共用引用契约。候选表达式从发布定义编译，客户端只传声明的字段值，来源引用的属性由提供方按当前权限读取。

### 模型字段文档

模型文档是开源底座对维护者和接口使用者的契约，必须与当前代码、数据库结构及领域规则一致，不从字段英文名猜测特殊语义。

- `model.entity` 中的实体及 `sm.system.entity` 基类必须使用简体中文 Javadoc 说明类型用途和每个非静态字段的持久化语义。普通块注释、仅有 `@author` 或重复英文标识符不能替代说明；实体不为满足接口文档而添加 `@Schema`。
- `model.form`、`model.vo` 中的数据模型，以及公共 `sm.system.form`、`Result`、`PageData`，必须在类型和每个声明的非静态字段上填写中文 `@Schema(description = "...")`。规则同时覆盖 record 组件与嵌套数据模型；仅填写 `title` 或类级说明不代表字段已说明。继承字段由声明方维护，不在子类重复定义。反序列化器等技术协作者和编译器／Lombok 生成成员不属于数据模型。
- 普通字段由 Javadoc 或 `Schema.description` 单一承载说明，不机械复制两份相同文字。特殊处理、非直观业务约束继续补充中文注释。说明应区分业务身份与数据库 ID、文件 ID 与业务附件关联 ID、编码与展示名称等不同概念。
- 字段说明末尾不加句号；普通 `id` 字段直接写 `ID`，不加“记录”等修饰。Javadoc 使用多行格式，`/**`、` * 字段说明` 和 ` */` 分别独占一行。`id` 的 `ID` 说明是中文正文检查的明确例外，不扩展为允许其他字段使用英文占位说明。
- 数量、容量、速率、时长和比率应说明单位及必要的统计口径；比率应明确原始值与展示百分比的关系。可用性标记、未知值、负值哨兵及 null 有特定含义时必须解释，不将未知描述为零。
- 字符串状态和类型应说明允许值或指向所属稳定枚举；复杂集合、Map 和动态 JSON 应说明元素、键值及受控边界。条件必填、默认值、修改时的版本要求和字段间依赖应按真实行为描述。
- 文档注解不替代 Bean Validation、Service 业务校验或权限判断。无条件必填优先由实际校验注解表达，不为文档效果新增校验或将条件必填错误标为全局必填。
- 密码哈希、加密存储值、浏览器密文、脱敏响应和一次性凭证应明确各自语义；示例不得包含真实凭据。文档完善不改变序列化、敏感字段访问或业务行为。

类型和字段的文档注解由装配级 ArchUnit 门禁检查，实体 Javadoc 使用 JDK 编译器语法树检查；二者不能证明说明的业务准确性，单位、状态取值和特殊约束仍须结合所属实现评审。验证入口见[质量验证](../development/verification.md#后端)。

### 业务时间

平台固定使用 `Asia/Shanghai`。单据日期使用 Java `LocalDate`、PostgreSQL `date`、JSON `yyyy-MM-dd`。业务日期时间使用 Java `LocalDateTime`、PostgreSQL `timestamp without time zone`、JSON `yyyy-MM-dd HH:mm:ss`，统一解释为北京时间。浏览器只在需要换算或计算当前日期时处理时区，普通显示和提交沿用接口的无偏移格式。

应用启动固定 JVM 默认时区，pgJDBC 以此初始化 PostgreSQL 会话。相对日期筛选、Cron 执行、Cron 预览和下次触发时间使用同一业务时区。一次查询只获取一次基准日期，时间边界测试使用固定 Clock，覆盖北京时间午夜、月末和跨年。签名、心跳新鲜度及耗时等内部技术逻辑可继续使用瞬间或时长，进入业务日期时间边界时转换为北京时间。

### 字段与实现

- 主键使用 `IdType.ASSIGN_ID`；可修改聚合使用 `@Version` 乐观锁。
- 业务单据继承 `BaseBillEntity`，统一使用 `org_id` 表达单据所属组织。申请人、经办人等非通用角色字段保留在具体聚合。标准状态和业务扩展遵守[单据状态架构](./bill-status.md)。
- 查询条件优先使用 `LambdaQueryWrapper` 和方法引用，禁止裸表名或字段名字符串。
- Stream 只用于链路简单、无副作用的集合筛选、映射和归约；不得在流内执行数据库查询、缓存访问、外部调用或修改流外可变状态。关联查询应先批量加载；树结构、多层分组和路径遍历应建立显式索引并使用清晰的普通循环。
- XML Mapper 的主表别名为 `a`，JOIN 表按出现顺序使用 `b`、`c`、`d`。
- 具有独立业务身份的主数据和业务单据使用 `number` 作为业务编码。
- 明细使用 `*Entry`，只保留 Entity、Mapper、Form 和 VO，通过 `parent_id` 关联主表；删除主单时先显式删除明细，不使用数据库级联删除。
- `*Util` 是不依赖 Spring 的纯静态工具类；`*Helper` 是依赖 Spring 注入或配置的组件。

## 外部 HTTP 调用

- 后端同步 HTTP 调用统一使用 `HttpClientHelper`；业务侧按需使用 `*Gateway` 封装第三方协议，Controller 禁止直接调用。
- 外部请求必须设置合理超时，默认不重试，且原则上不得放在数据库事务中。Cookie、令牌、密钥及敏感请求响应正文不得写入代码、日志或异常，不得将该能力暴露为接收用户任意 URL 的通用代理接口。
- `HttpClientHelper` 的请求超时覆盖发送到收完正文的全过程。完整 URI 保留原有转义和查询参数次序，`queryParam` 接收未编码的名称和值。超时或中断会取消本地等待，远程写入结果仍按[命令重试与结果不确定](#命令重试与结果不确定)处理。
- `HttpClientHelper` 在接收过程中按实际字节限制响应，配置 `smart-manage.infrastructure.http.max-response-bytes` 默认 8388608；有正文响应声明长度已超限时立即拒绝，缺少长度或分块传输仍累计检查。HEAD、1xx、204、205、304 等协议规定无正文的响应跳过 `Content-Length` 预判（HEAD/304 的值可以表示资源长度），但仍保留实际接收字节限制；304 的成功或失败仍由调用方的 HTTP 状态策略决定。超限取消接收并返回安全的 `RESPONSE_TOO_LARGE` 分类，不先完整读入再检查，也不自动重试。
- 分页拉取和聚合查询应按真实成本明确总期限、并发预算、最大范围和结果上限，单次 HTTP 超时或返回页大小不能代替整轮预算。本地并发槽仅保护当前节点资源，不代表集群互斥。

### 命令重试与结果不确定

对重复执行会追加不可逆副作用的命令，先明确请求身份、参数摘要、授权范围及持久回执；回执与业务写入在同一事务提交，同请求不同参数拒绝，重放仍须鉴权。普通乐观锁、按钮禁用和确认弹框不能替代业务幂等。未涉及这类副作用的普通查询和更新不强制引入回执表或通用框架。

网络超时、断开和通用服务端错误不能证明命令未提交；结果未知时保留同一请求身份与参数，禁止自动生成新命令。只有服务端明确保证未产生副作用的拒绝才可重新发起；后续拒绝不能推翻此前未知请求可能已提交的事实。保存成功后的页面刷新、复制失败属于后续动作失败，不得反馈为保存失败或再次执行写入。

## 依赖治理

- Spring Boot Parent / BOM 已管理的依赖版本不得重复显式声明。
- Spring Boot 未管理、由项目主动选择的第三方依赖版本必须统一声明在 `<properties>` 中，并在 dependency 或插件配置中通过属性引用，禁止直接硬编码版本号；同一组件族共用同一版本属性。
- 只有存在明确兼容性、安全或功能原因时才允许覆盖 Spring Boot 管理的版本，覆盖必须显式且说明原因。Maven Plugin 或 annotation processor 需要显式版本时，优先复用已有版本来源。

## 缓存、文件和任务

- 共享会话与一次性票据使用 Redis；用户启用状态、凭据代际及角色权限以 PostgreSQL 为鉴权权威，每次受保护请求直接校验，不通过缓存删除维持撤权正确性。进程内缓存只允许保存可丢弃、可重建且允许节点间短暂不一致的数据，并必须定义版本、短 TTL 或跨节点失效机制。
- 用户认证状态使用 Redis。
- 缓存监控只通过公开 `CacheService` 提供业务入口；Redis 原始访问属于模块内部技术能力，不形成第二个公开 Service。
- `FileStorageService` 抽象 Local、FTP、S3/MinIO 等存储实现；单实例生产可以使用具备持久化、备份和恢复能力的 Local，生产多实例部署必须使用所有实例可访问的共享对象存储。
- 文件存储同时支持客户端上传和服务端生成流。对象前缀必须由 `FileStoragePurpose` 或业务资源注册产生，业务代码不得自行拼接物理目录。附件、导入源、导出结果、错误报告和一次性凭据共享存储适配，但分别维护授权与生命周期。
- 有下载次数、有效期或清理状态的生成文件必须登记为受管理制品；一次性文件成功下载后进入待删除状态，物理删除失败由集群任务幂等重试。
- 附件上传和制品创建若加入外层事务，登记返回后仍须在确认回滚时补偿本次文件，提交结果不明时保留对象。
- 附件和文件制品清理入口拒绝已有事务，确保失效状态先提交、行锁先释放，再删除物理对象。清理任务按 ID 分批处理过期制品、待删除对象和超时下载声明。单条失败留待下轮重试，不影响后续批次。
- 一次性凭据制品在打开文件流前，必须校验当前用户为所有者、制品有效且可下载，并通过带并发版本检查的事务更新原子占用下载资格；占用失败不得开始传输。完成或释放操作必须匹配同一次下载声明，不能处理其他请求的占用。
- 打开文件失败或读取不足登记长度时可释放同一次下载资格。一次性凭据最后一段写入报错时无法判断是否已完整发出，保留声明待超时失效。按登记长度完整写入响应流后即确认交付，关闭输入流或完成状态写入失败均不得释放资格。服务端传输完成不等于确认客户端收到文件，不得以客户端未确认接收为由重新开放一次性秘密。
- 超时仍未完成的一次性凭据下载声明必须按结果不确定处理，使制品失效并进入待清理状态，不得套用普通制品的超时恢复逻辑重新开放下载。
- 附件上传大小、扩展名、MIME 和临时有效期由 `t_sys_attachment_config` 单例统一管理；业务资源注册只负责稳定资源身份、上传权限和对象级授权，禁止各单据复制全局文件限制。
- 数据库事务和外部文件存储不能原子提交，写操作必须定义补偿语义。
- 异步日志、线程池和 Quartz 执行必须显式传播并清理 Trace ID。
- Quartz 使用共享 PostgreSQL JobStore 和集群锁；应用级互斥不得使用 JVM 锁或本地 `Semaphore` 冒充分布式互斥。
- 应用实例位于 Nginx 等受信反向代理之后时，只能按部署配置解析转发头；不得无条件信任客户端提供的 IP 头。
- 多实例详细边界、当前差距和验收要求见[部署与多实例架构](./deployment.md)。

## 通用业务资源

附件、评论和审计等通用能力通过轻量 `BusinessResourceRegistry` 识别业务对象。代码模块通过 `BusinessResourceRegistration` 注册固定资源，开发平台通过 `BusinessResourceProvider` 按当前发布记录解析设计资源。两种提供方均由 Spring 装配，使用业务模块实现的 `BusinessResourceAccessPolicy`。公共层只负责登记、冲突检查和授权路由，不从实体、接口或物理表猜测权限。

- 资源类型使用 `{domain}.{application}.{resource}` 稳定编码，不随 Java 包名或页面名称任意变化。
- 授权动作按读取、绑定、解除和删除分别表达，未知类型、资源不存在或策略异常时默认拒绝。
- 业务模块负责资源存在性、状态、数据范围和当前用户权限；公共层禁止直接查询可选业务模块的数据表。
- 设计单据的发布指针与目录在同一事务切换。资源解析只读取当前发布版本，角色配置可列出未启用应用，运行操作另查可用性。不能把发布结果或人员权限写入进程常驻注册表。
- 业务键原样保留合法下划线。设计资源的对象存储前缀由平台按设计主键生成，静态资源的存储位置保持原样。设计文件不能指定存储路径、授权器或范围查询语句。

新增或显著扩展模块的实现流程见[模块开发指南](../development/module-development-guide.md)，编译、测试和风险匹配要求见[质量验证](../development/verification.md)。

## 自动化架构契约

后端 `mvn test` 通过 ArchUnit 对编译后的生产类强制执行以下 Java 架构边界，不建立历史违规基线，也不忽略真实依赖：

- `domain -> system -> infrastructure` 的顶层依赖方向，禁止遗留 `sm.framework` 包；
- Domain 对 Infrastructure 仅允许依赖显式开放的技术 Contract，当前为 `SmMapperConfig`；
- 任意不同顶级 Domain 之间只能依赖目标 Domain 的显式稳定 `contract` API，所有 Domain 一视同仁，禁止跨领域实现级耦合；
- Contract 只容纳稳定接口和 Command、Query、Reference、Result 等边界模型，禁止放入 Controller Form、VO、Entity、Mapper 或 TxService；
- DataScope 跨领域消费者只依赖 `sm.system.datascope` Contract，解析实现与角色配置仍属于系统管理领域；
- Controller 不得依赖 Mapper 或 TxService；
- Service 和 TxService 只能依赖所属模块的 Mapper；跨模块读取或写入必须调用能力提供方发布的 Contract 或职责明确的公开 Service；
- 公开 Service 不得声明事务，`@BizLog` 只允许标注公开 Service 的公开方法；
- TxService 位于模块 `service` 包、保持包级可见、声明类级
  `@Transactional(rollbackFor = Exception.class)`，且只允许同包公开 Service 调用；
- `*Writer` 位于模块 `service` 包、保持包级可见且不得声明事务；多个 TxService 通过 Writer 复用事务内写能力，禁止 TxService 互调；跨模块事务参与通过不创建事务的最小 Contract 暴露；
- 领域 Controller、Service、TxService、Mapper、Converter、Entity、Form 和 VO 的包位置；
- Controller、模型和常量不得依赖 Mapper，Converter 不得依赖 Mapper、Service、缓存、安全上下文或外部资源；
- Entity、Form、VO 不得反向依赖 Controller、Service 或 Mapper；
- 公开 Service 的标准详情方法使用 `detail`，不得暴露通用 `getById` 入口。

这些规则集中在 `sm.architecture.ArchitectureContractTests`，随 Maven Surefire 自动进入本地测试和 CI quality gate。文件、配置、Flyway、文档、前端源码和生成文件等仓库级约束继续由专用测试或脚本承担。高风险公开入口使用运行时 `@AdministratorOnly`，由统一切面在进入目标方法前校验真实 `administrator` 身份；ArchUnit 只约束注解位置并禁止领域代码散落直接校验，切面的拒绝顺序和运行时语义由行为测试验证，不读取 Java 源码或用正则匹配方法体。
