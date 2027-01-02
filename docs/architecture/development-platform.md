# 开发平台与业务对象

[架构总览](./overview.md)定义领域和模块边界。本文说明同一应用如何组合代码模块和设计器发布的业务对象。各项操作的具体约束由下文链接的模块文档维护。

## 选择开发方式

| 业务需要 | 实现与责任归属 | 接入方式 |
| --- | --- | --- |
| 已有 Java 业务聚合，或需要专门的状态、事务和页面交互 | 所属模块维护实体、表结构、授权、命令与页面 | 按需[登记业务对象](../platform/development/bill-object.md#代码模块如何接入)，分别声明可用的读取、引用或写入能力 |
| 使用标准单头、分录、列表、表单和操作 | 设计者维护实体、控件、规则和绑定，平台按发布版本生成业务表并提供运行页面 | [单据设计器](../platform/development/bill-design.md)、[操作与事件](../platform/development/bill-actions.md) |
| 维护可被其他对象选择的资料 | 设计者配置平铺、树形或分组资料，已有代码资料也可公开只读引用 | [业务基础资料](../platform/development/master-data.md)、[引用契约](../platform/development/bill-object.md#开放为引用目标) |

两种定义来源共用[业务对象目录](../platform/development/bill-object.md)。同一对象键只有一个提供方。登记代码对象不会把其持久化、授权或业务操作移交给设计器。跨对象协作按所需能力选择提供方，调用路径见[后端架构](./backend.md#跨单据业务操作)。

## 从设计到运行

1. **定义结构。** 实体决定字段归属与存储，大纲决定界面上的控件及容器顺序。字段和控件分别有稳定标识。调整位置不改变字段归属，移除控件也不等于删除字段。表单、列表和资料选择界面各自配置，按同一对象定义解析。详见[设计与预览](../platform/development/bill-design.md#设计与预览)。
2. **发布版本。** 保存草稿和本地预览均不改表。发布预检计算结构与依赖变化，执行时重新核对。平台及代码模块的固定表由 Flyway 管理，设计对象的业务表由[单据发布器](../development/database.md#单据发布器的管理边界)按实体的表名维护。表名沿用领域规范，定义来源由目录区分。
3. **接入应用。** 发布登记[功能、菜单与操作](./feature-and-permission.md#设计器发布的功能)。工作台根据已授权的页面身份加载[通用运行页面](./frontend.md#已发布单据)。应用是否上线、是否能进入页面、是否能操作某条记录及读写某个字段分别判断。见[应用生命周期](../platform/development/app-workspace.md#应用创建与上下线)、[数据权限](./data-permission.md)及[字段权限](../platform/development/field-access.md)。
4. **处理业务数据。** 运行页使用正式定义，服务端按当前权限、单据状态和数据版本完成校验。对象的定义版本标识结构，单据实例的版本用于检测并发编辑。旧单据或旧页面的输入不能按新结构静默解释，升级路径见[结构变更与存量数据](../platform/development/bill-design.md#结构变更与存量数据)。

## 跨对象协作

| 场景 | 数据来源与执行边界 |
| --- | --- |
| 查询、展示与带入 | [业务对象引用](../platform/development/bill-design.md#配置业务对象引用)按目标公开属性和权限读取。单选属性按当前授权值展示和筛选，带入本单字段的值随本单保存。单头、父行和同行依赖统一检查，具体见[过滤来源和字段携带](../platform/development/bill-design.md#过滤来源和字段携带)。跨对象访问通过提供方契约完成 |
| 界面与写入扩展 | 编辑、列表插件分别响应页面事件。[业务规则](../platform/development/bill-design.md#业务规则)与[函数](../platform/development/formula.md)表达计算和校验，[操作服务](../platform/development/bill-actions.md)由服务端在对应事务内执行，批量命令声明逐单或整组提交。界面事件不能替代写入校验 |
| 生成下游单据 | [单据转换](../platform/development/bill-conversion.md)以两端对象的公开契约编译映射。试算只准备候选。正式下推由目标提供方建单或追加到指定草稿，同一事务记录关联及适用的反写。分组时保留每笔来源和分配量，额度按规则与源行分别计算。手工转换、流程服务和累计反写各自核对支持范围 |
| 审批与自动节点 | [工作流自动下推](../platform/development/bill-conversion.md#工作流自动下推)按审批轮次和流程绑定的规则版本执行。原申请人在原组织的当前权限、幂等回执和业务结果由服务端核对 |
| 统计与首页 | [报表](../platform/development/report.md)绑定来源版本，单头统计按单据去重。明细按指定实体行或分配记录统计，代码单据由提供方显式开放批量读取。源单权限和报表查询权共同生效。首页卡片复用统计报表 |
| 导出与打印 | [打印模板](../platform/development/bill-print.md)独立发布，按版本绑定设计单据或报表。报表输出与查询使用同一统计口径。服务端生成制品，领取时复核授权和数据快照 |

## 复用与交付的选择

| 目的 | 入口 | 对既有环境的影响 |
| --- | --- | --- |
| 复用一张单据或一条规则 | [业务模板与单据复制](../platform/development/bill-templates.md)、[转换规则文件](../platform/development/bill-conversion.md#复用一条规则) | 在设计端继续编辑，引用和插件依赖另行核对 |
| 在同一环境创建独立应用 | [应用复制](../platform/development/application-release.md#创建独立应用) | 生成新的对象身份并重映射依赖，副本独立维护 |
| 一起发布互相依赖的资源 | [协同发布](../platform/development/application-release.md#协同发布) | 同一应用内核对版本和影响范围，涉及生效的审批切换时走方案审核安装 |
| 跨环境安装和升级 | [应用方案](../platform/development/app-solution.md) | 交付已发布的设计资源和选择的目录。含流程时先做目标环境映射与核准，再执行安装和审批切换。代码、业务数据、人员与角色授权留在各自环境 |

设计文件、应用方案和数据库备份用途不同。恢复设计历史会产生可核对的[修正稿](../platform/development/bill-design.md#版本历史与修正稿)。恢复业务数据需按[数据库规则](../development/database.md#单据发布器的管理边界)同时恢复相关发布记录与业务表。

## 业务样板

- [采购申请](../../smart-manage-server/domains/demo/docs/procurement/purchase-requisition.md)展示强类型主从单据。[采购业务链](../../smart-manage-server/domains/demo/docs/procurement/purchase-chain.md)串联多来源分配、交货计划、订单审批、分批入库、执行报表与打印。
- [请假申请](../../smart-manage-server/domains/demo/docs/office/leave.md)展示代码单据与审批的接入。
- [差旅](../../smart-manage-server/domains/demo/docs/office/bill-examples.md)展示资料引用、出差申请下推生成报销草稿及方案升级。
- [设备维修](../../smart-manage-server/domains/demo/docs/repair/repair.md)展示从空应用配置设备、报修、生成维修工单、费用统计及投用检查。单项设计文件用于自主搭建，同源两版完整方案用于首装、审批切换与升级。需要独立演进时先复制应用。
