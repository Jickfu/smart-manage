# 业务对象目录与跨单据操作

内置管理员从「系统服务 → 开发平台 → 业务对象目录」进入，站内入口为 `?app=development&entry=bill_object`。按领域、应用或定义来源筛选，输入单据名称或对象键搜索。点击对象键查看单据头、各分录、系统字段和支持的操作。选择实体或搜索字段可缩小范围，展开行可查看枚举编码、停用标记或引用属性。

对象类型分为单据与[业务基础资料](./master-data.md)，两者都支持代码声明和设计器发布。资料在对象目录仅公开引用能力、名称和允许选择的属性，维护权限由所属应用独立控制。

## 哪些对象出现在目录

- **代码定义**由业务模块显式登记。只提供结构的单据不开放读写操作。已安装演示领域时，可以查看[请假申请](../../../smart-manage-server/domains/demo/docs/office/leave.md) `demo.office.leave` 的定义版本 2。
- **设计器**使用[单据设计器](./bill-design.md)当前发布版本的名称和结构。新建草稿、修改已发布单据的设计草稿都不改变目录，发布成功后才切换版本。

两者共用稳定对象键。同一对象不能同时由两种来源接管。领域须启用，功能键和应用归属必须匹配。普通应用须启用，[开发平台创建的应用](./app-workspace.md#应用创建与上下线)在开发中或下线后仍可查看设计目录。能查看定义不代表能调用业务操作，运行入口另行核对应用状态。未安装的代码模块不会因库内残留菜单而自动登记。

设计单据的子分录在公开的实体列表中保留独立的业务键，`BillDescriptor.Entry.parentEntryId` 指向父分录的稳定标识。授权整单的 `BillDocument.Row.parentRowId` 指向同一单据中的父行 ID。批量导出和读取使用相同归属。跨单据新增草稿若同时提供父子行，使用 `BillDraft.rowLinks` 为相应分录按输入顺序绑定临时行键，子行引用临时父键，不能提交持久化行 ID。

目录只返回业务结构。列表和详情分别使用 `POST /sys/development/bill-object/list` 与 `POST /sys/development/bill-object/detail`，详情参数是 `objectKey`。不提供数据行、物理表列、布局树、脚本和插件实现。目录列出的操作说明提供方已实现哪些能力，实际调用仍须授权。

## 如何描述结构

[BillDescriptor](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/BillDescriptor.java) 按定义版本公开单头字段和分录。定义版本由代码提供方维护或随设计发布递增，用于识别结构变化。单据实例的 `header.version` 是数据版本，不能替代定义版本。

| 属性 | 使用方式 |
| --- | --- |
| 字段、分录的 `id` 与 `key` | 稳定标识用于核对定义，业务键用于访问值。单头为 `head`，各分录内部单独解析字段键 |
| 保存必填 | 表示静态保存要求，包括最少选择一项。仅提交必填不计入，条件必填和行间规则由保存操作按当前值判断 |
| 创建可写 | 表示允许作为新草稿入参。固定只读、隐藏和合计字段由目标操作维护，条件只读等约束按实际值复核 |
| 引用属性 | 所有引用提供标识、编码和名称。业务对象可额外选择目标单头公开属性，按稳定属性标识读取，不递归展开。失效时仅保留原标识 |
| 系统字段 | 摘要包含标识、编号、业务日期、状态、数据版本。创建时单独传业务日期，单据 ID、行 ID、编号、状态和归属由目标业务维护 |

## 代码模块如何接入

按[强类型单据登记示例](./bill-design.md#强类型单据如何登记元数据)提供 `CodeBillProvider`。有分录时，在 `@BillDefinition.entries` 中为每个单据体声明 `@BillDefinition.Entry`，指定标识、业务键、名称和行类型。行类型也只读取显式标注的字段。通过 `@BillField` 声明保存必填、创建可写、长度、精度或枚举项，引用另加 `@BillReference`。这些声明不会修改原实体、生成表或开放业务权限。

需要开放操作时让同一个提供方实现 [CodeBillOperations](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/CodeBillOperations.java)。在所属模块内检查当前用户、功能权限、当前组织、数据范围和业务规则。通过原生聚合写入逻辑分配编号和持久化，不能靠反射将输入复制到实体。参考[请假申请提供方](../../../smart-manage-server/domains/demo/src/main/java/sm/domain/demo/office/leave/service/LeaveBillProvider.java)。

### 开放为引用目标

单据设计器发布的对象支持 `REFERENCE`。代码单据通过实现 [CodeBillReferences](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/CodeBillReferences.java) 单独开放该操作。代码资料通过 [CodeMasterDataProvider](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/CodeMasterDataProvider.java) 提供只读引用。设计资料的[引用与维护权限](./master-data.md#授权与使用范围)独立授予。提供方在查询、批量回显和写入校验时执行相同的权限、组织及数据范围检查，按单头去重、稳定排序和分页。按 ID 查询时，缺省表示未限定，空集合表示无候选。仅返回请求中已经验证的属性。

设计对象的属性查询在单头或对应分录范围内按授权关联，分页前完成筛选。代码对象由提供方返回授权结果，平台只在能完整取得结果时执行分组条件和属性查询。候选关键词范围或属性查询的授权记录超过 1000 条时拒绝截断，需缩小候选关键词范围或改按引用字段本身查找。无权读取的属性不能用作筛选值。

代码单据与代码资料的引用要求交互登录身份。即使转换两端都是设计单据，[流程自动下推](./bill-conversion.md#工作流自动下推)需要读取这些代码引用时会在流程预检和执行时阻断，不能借用审批人的会话。

引用字段的 `objectRef` 记录对象键、版本、名称字段和属性清单。自定义属性以 `field:` 加目标字段标识命名，单据的公共属性包括 `bizDate` 和 `billStatus`。标识、编码、名称对应 `id`、`number` 和 `name`。属性值使用无损文本，枚举和状态返回编码。设计对象重新发布时按当前版本核对稳定标识及类型，兼容的布局调整不要求引用方重新发布。代码对象版本须精确匹配，升级后需在引用方更新版本并重新发布。

[引用的设计步骤](./bill-design.md#配置业务对象引用)区分列表实时回显与本单可编辑的取值快照。整单读取时，单头与每条分录的 `references` 按本单字段业务键分组，保留多选顺序。读取不到的引用不返回目标名称、编码和属性。独立保存到本单字段的值受本单权限控制。

## 服务端调用

调用方在可写事务中使用 [BillObjectGateway](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/BillObjectGateway.java)，按对象键和定义版本执行。发布单据在事务内持有发布版本共享锁。外层操作负责业务日志、幂等及失败回滚，不能吞掉目标操作异常后提交部分结果。

| 操作 | 输入和结果 |
| --- | --- |
| `lockDefinition` | 管理员编辑、发布或试算转换规则时锁定对象当前版本。读取目录不能代替实际数据授权 |
| `currentDefinition`、`authorizedDefinition` | 业务调用按读取或创建权限取得当前定义，后者还必须匹配指定版本。预检创建草稿时核对本组织新增和读回范围，代码单据通过 `CodeBillOperations.requireAccess` 核对原操作权限 |
| `header`、`authorizedHeader` | 按详情授权和数据范围读单据摘要。后者同时返回已授权单头的实际组织，用于定位跨组织可见单据的上下游关系 |
| `lockSource` | 下推写入前复核当前组织的源单，设计单据直接持有排他锁 |
| `lookup` | 按对象批量联查当前编号和可编辑性。设计单据按正式读取范围过滤，结合单据状态与本组织保存范围判断可编辑性，不锁业务行。代码单据提供方须实现 `CodeBillOperations.lookup`，只返回有详情权限的记录，并按各单据当前归属、权限和状态决定能否编辑。空集合仅核对对象读取权，不读取业务数据 |
| `constantPage` | 在允许固定取值的目标基础资料字段上，按当前组织、用户、分类及字段过滤检索或回显候选 |
| `prepareDraft` | 目标具有 `PREPARE_DRAFT` 时开放。与正式创建共用权限、赋默认值和写前校验，返回无编号的候选与未覆盖项。代码提供方显式实现 [CodeBillPreparation](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/CodeBillPreparation.java)，可参考请假申请 |
| `query` | 页码从 1 开始，每页 1 至 100 条，可传完整单号。按单据分页，仅返回当前组织已授权的源单摘要。界面展开多行分录不会重复计数 |
| `read` | 按 ID 核对当前组织、详情权限及数据范围，锁定源单单头。返回单头值、按业务顺序排列的分录行与行 ID、各实体的引用回显。不得仅凭列表权限读取 |
| `createDraft` | 传预期组织、业务日期、单头值和按分录键分组的新行，返回目标单据 ID。仅新增暂存单，不更新、提交或审批已有单据 |
| `createDraftWithReceipt` | 新增时逐行提供分录内唯一的临时标识，写入后按标识返回行 ID。含分录的代码目标须实现 [CodeBillRowReceipt](../../../smart-manage-server/platform/src/main/java/sm/domain/sys/development/billdesign/contract/CodeBillRowReceipt.java)，通过 `ROW_RECEIPT` 显式开放回执 |

业务字段中的整数、小数、日期、日期时间和引用 ID 使用无损文本，布尔值保留布尔类型，多选值使用有序字符串列表。缺省字段与显式清空不同，设计单据缺省的可写字段按目标默认规则初始化，显式空值须满足目标保存约束。枚举使用编码，引用传标识，不能把显示名称作为引用凭据。

[单据转换](./bill-conversion.md)负责字段映射、试算、下推、关联与反写。设计器单据在正式写入后、删除前通过 `BillMutationListener` 同步维护关联，`BillPublicationGuard` 保护有效的反写绑定。代码单据修改已保存明细时须在原事务中向 `saved` 提交持久化行 ID 集合，删除前调用 `deleting`。可参考[采购申请](../../../smart-manage-server/domains/demo/docs/procurement/purchase-requisition.md)。两份[差旅样板](../../../smart-manage-server/domains/demo/docs/office/bill-examples.md)仍可独立安装、发布和录入。
