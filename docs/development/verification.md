# 质量验证

本文档是编译、测试、静态检查、构建、生成器和迁移验证的唯一命令来源。架构和领域文档只说明需要保护的风险，不重复维护具体命令。

验证应与改动风险匹配。以下命令是代码修改的最低门槛，不能通过降低规则、忽略错误或手工修补生成文件来绕过。

## 按改动类型选择验证

多种改动取对应要求的并集；已完成且覆盖最终改动的检查无需无故重跑。环境缺失或检查跳过必须标记未验证，不能计为通过。

| 改动类型 | 必须执行的验证 |
| --- | --- |
| 纯文档、AGENTS、项目 skill | 检查相对链接、章节锚点、真实源码路径、格式和事实一致性；执行 `git diff --check` 及下述模块约定脚本；skill 修改还需核对元数据和入口引用。无需 Maven 编译、前后端构建或浏览器验收 |
| 后端代码 | [后端](#后端)最低门槛及相关风险测试；只有该节明确的简单改动例外可仅编译 |
| 前端代码 | [前端](#前端)全部静态检查、格式、测试与构建；页面交互或视觉改动增加[浏览器验收](#浏览器验收) |
| 页面注册源 | 前端门槛，加[首次生成审查与再次生成稳定性](#页面注册生成) |
| 数据库结构、初始化数据、迁移顺序或验证脚本 | [Flyway 空库验证](#flyway-空库验证)，包含真实 PostgreSQL 测试 |
| PostgreSQL 测试保护的权限、凭据、事务或并发行为 | 即使未修改迁移，也必须执行[真实 PostgreSQL 验证](#真实-postgresql-验证) |
| 新增或显著扩展模块、治理入口或门禁引用 | 模块约定脚本，并叠加实际代码和风险所需检查；调整门禁还须验证其相关行为 |

文档检查覆盖 README、CONTRIBUTING、AGENTS、docs、项目 skill 及脚本的反向引用。移动章节时检查锚点；区分真实路径与 `{领域}` 等示例占位符，不为消除死链创建空文件。

跨端任务入口还由模块约定脚本检查根 AGENTS、协作导航、后端和移动端入口到各自权威正文的关键引用；移动端入口还须保留安全、数据权限和数据脱敏正文引用，模块指南及 skill 须保留移动端入口。这只证明阅读路径存在，不证明任务已执行或正文语义无冲突。格式检查可从仓库根目录执行：

```bash
git diff --check
```

## 模块约定

仓库的 PowerShell 脚本统一要求 PowerShell 7 或更高版本。Windows、Linux 和 macOS 均从仓库根目录使用 `pwsh`。执行 `pwsh --version` 可查看版本。

新增或显著扩展业务模块时，先执行仓库级确定性约束检查：

使用[快速开始的环境要求](../../README.md#环境要求)准备 Node.js 和 pnpm。页脚语法树检查依赖前端锁定的 TypeScript，首次运行前在 `smart-manage-web` 执行 `pnpm install --frozen-lockfile`。缺少运行时或依赖时检查失败，不跳过该门禁。

```powershell
pwsh -NoProfile -File scripts/verify-module-conventions.ps1
```

该脚本检查文档与 skill 路由、页面注册字段、前端内联样式、重复默认字号和 Controller 权限注解常量等文件或前端源码约束。Java 类型、包、注解和依赖边界统一由后端 ArchUnit 测试验证，脚本不重复扫描 Java import。业务状态、数据安全和交互语义仍必须通过评审及风险驱动测试验证。

领域装配检查按[新增领域](./remove-demo.md#新增领域)核对两端共同支持的名称和保留名。扫描时忽略 Maven 的 `target` 构建输出，声明同名业务领域仍会失败。真实领域目录须与聚合声明和前端目录一致。修改目录发现或声明比对规则时，执行以下目录夹具回归测试；CI 同步验证无业务领域时允许省略聚合模块与依赖容器、构建输出被排除、未声明的真实领域仍被拒绝：

```powershell
pwsh -NoProfile -File scripts/verify-domain-assembly.tests.ps1
```

当前检查清单如下：

| 分类 | 检查内容 | 违规后的修复方向 |
| --- | --- | --- |
| 治理文件 | 仓库首页、文档导航、统一规范首页、前后端及移动端规范入口、协作导航、模块开发指南、前端规范正文、前端页面指南、模块模式目录、模块开发 skill 及其代理配置必须存在 | 恢复规定文件；规范调整时同步更新仓库治理入口 |
| 文档与 skill 路由 | 根目录、桌面管理端、后端平台、组合根和每个可选领域的 `AGENTS.md` 必须指向模块开发指南。组合根与各可选领域还须引用平台后端规则。根目录、前端 `AGENTS.md` 和模块 skill 还须指向 `docs/design/README.md` 与 `adaptation-boundaries.md` 的对应相对路径；前端继续明确指向 `../docs/development/frontend-page-guide.md`；模块 skill 引用本脚本 | 补充明确的文档路由或校验步骤；静态引用检查不能证明脚本已实际执行 |
| 设计术语 | `docs/design/` 的 Markdown 正文不得出现外部参考品牌名称，来源及研究材料保留在提案目录 | 使用项目术语；不通过改动图片或删除第三方源码许可信息规避要求 |
| 前端样式 | `smart-manage-web/src/domain` 下的 TSX 文件不得使用内联 `style` | 使用项目既有样式文件、组件能力或设计 token |
| 前端字号 | `smart-manage-web/src` 下的 CSS 不得重复声明 `font-size: 12px` 或 `font-size: var(--ant-font-size-sm)` | 由全局主题提供默认密度；标题、骨架、图标和特殊展示按明确语义使用 token 或保留必要字号 |
| 操作反馈 | 除统一封装自身外，前端不得直接调用 Ant Design `message` 的操作反馈方法 | 改用 `useOperationFeedback` |
| 操作确认 | 前端不得直接调用 `Modal.confirm` 或使用 `Popconfirm` | 改用 `useOperationConfirm` |
| 弹框页脚 | `AppModal.footer` 渲染树中的按钮不得被 `Space`、`Flex` 或 `div` 包裹，`PermissionActions` 必须在属性展开后显式传 `grouped={false}` | 使用 Fragment 或按钮数组，由 `AppModal` 统一控制 `12px` 间隔；特殊布局先评审公共契约 |
| 列表省略声明 | `ListPage` 每个叶子列必须显式声明 `ellipsis`；`false` 必须有紧邻属性的中文业务原因注释 | 文本列使用标准 `ellipsis: true` 或配置对象，特殊业务显式声明例外，不用运行时默认值或固定行高掩盖遗漏 |
| 页面接入 | `ModalEditPage` 可静态解析的标题只含基础名称；带标签普通 `Form.Item` 直接位于 `FormFieldCell` 且声明 `sm-edit-field-content` | 使用标准字段布局；专用代码编辑器按页面指南保持独立布局 |
| 文档链接 | Markdown 本地链接按 Git 路径大小写核对文件、目录及章节锚点，包括未暂存的新文件。忽略文件和仓库外路径不能作为目标。平台和可选领域的模块文档在 `docs/README.md` 中须有链接，领域提案除外 | 修复真实链接；不为失效引用制造空文件，不访问网络或解析模板占位符 |
| 后端权限 | Controller 的 `@SaCheckPermission` 不得直接填写权限编码字符串 | 引用对应模块的权限常量 |
| 页面注册 | 至少存在一个 `pageRegistration.ts` 或 `pageRegistration.tsx`，每个注册项都必须声明 `componentKey`、`featureKey` 和 `pageType`，且 `featureKey` 不得为空 | 补全显式注册字段，使页面与稳定功能身份建立关联 |

页脚检查由 `smart-manage-web/scripts/modal-footer-conventions.mjs` 使用 TypeScript AST 扫描整个 `src` 下的 TSX，识别组件导入别名、内联 JSX、数组、条件分支及同文件变量的作用域绑定；不执行函数、不展开跨文件自定义组件或动态属性对象，也不验证最终计算样式。正反例与真实仓库扫描由同目录 `modal-footer-conventions.test.mjs` 随 `pnpm test` 执行。单独排查可在前端目录执行 `node scripts/modal-footer-conventions.mjs src`，新增脚本格式使用 `pnpm exec prettier --check "scripts/modal-footer-conventions*.mjs"` 检查。

页面接入检查由 `smart-manage-web/scripts/page-conventions.mjs` 扫描领域 TSX，识别导入别名、字面量/条件/模板标题及当前文件中的普通字段。它不执行函数或推断 Select 是否引用业务对象；无标签明细/隐藏值及专用代码编辑器不套普通字段检查。真实仓库和反例随 `pnpm test` 执行。动态标题、跨组件布局及实体引用语义仍须评审。

文档链接检查复用前端锁定的 CommonMark/GFM 语法树和 `parse5`。链接、图片、引用定义、标题和显式 HTML 锚点按各自语法解析，注释、代码块和行内代码里的示例不会被当成入口。外链、绝对部署路径和 `{领域}` 等模板不检查文件是否存在。路径大小写以 Git 清单为准，查询参数不属于文件名。

文档导航中的模块入口必须是可用链接。未使用的引用定义、图片和同名引用的后续定义不计入入口。检查范围为 `docs/platform/{应用}/*.md` 和 `smart-manage-server/domains/{领域}/docs/{应用}/*.md`，排除领域提案。检查不判断示例内容或业务语义是否正确。命令见[文档浏览入口](#文档浏览入口)。

脚本使用源码静态扫描完成这些适合机械判断的确定性检查，不等价于完整的架构或业务验证。以下内容不由该脚本负责：

- Java 类型、包、注解、可见性和依赖边界，由后端 ArchUnit 测试验证。
- Feature、权限、菜单、迁移和页面注册之间基于真实数据的完整一致性，由对应测试和 CI 校验验证。
- 业务状态流转、事务、并发控制、数据安全及交互语义，由代码评审和风险驱动测试验证。
- 编译、单元测试、静态检查、前端构建及 Flyway 空库迁移，仍需执行本文件后续章节列出的命令。

新增、删除或调整脚本检查项时，必须同步更新脚本顶部帮助、本清单及相关成功或失败提示。可使用以下命令直接查看脚本内置说明：

```powershell
pwsh -NoProfile -Command "Get-Help ./scripts/verify-module-conventions.ps1 -Detailed"
```

## 文档浏览入口

从仓库根目录检查文档导航、链接和章节锚点。链接与示例测试共用桌面管理端锁定的开发依赖。

```bash
node scripts/verify-doc-links.mjs
node --test scripts/verify-doc-links.test.mjs
```

页面指南与图表规范中标记 `contract=...` 的 TSX 接入片段使用前端锁定 TypeScript、真实组件类型和前端配置校验；从仓库根目录执行：

```bash
node --test scripts/verify-doc-examples.test.mjs
```

该测试仅在内存创建虚拟文件，不生成业务源码，不加载运行实例；有序操作片段的调用方变量由测试补充类型上下文，其他片段自带导入。正例保护列表、编辑、确认反馈及图表公开调用类型，反例拒绝不存在的 `SmChart.height` 和误用的 `EditPage.fields`。它不能检查命令 Promise 是否真的覆盖远端执行、权限正确性、实际渲染或数据口径，相关语义仍需评审及适用的行为测试。新增或修改这些片段及相关公共契约时执行该测试，格式检查使用前端锁定 Prettier：

```bash
cd smart-manage-web
pnpm exec prettier --check ../scripts/verify-doc-examples.test.mjs
```

CI 随文档检查器测试执行这项契约检查。新示例只有需要保护实际公共调用时才增加标记和上下文，不将所有说明性伪代码都强制变成完整页面。

仅修改 `tools/design-docs`、其正文范围或构建策略时，在独立目录执行：

```bash
cd tools/design-docs
pnpm install --frozen-lockfile
pnpm test
pnpm format:check
pnpm build
```

本地编辑预览使用 `pnpm dev`，静态产物验收使用 `pnpm preview`；均默认只监听 `127.0.0.1`。静态子路径构建前设置 `SM_DESIGN_DOCS_BASE=/design-docs/`，然后执行同一构建和预览命令；验收结束后取消该变量并恢复默认产物。

内容与配置改动需检查正式/待评审标记、中文及规则编号搜索、图片、章节锚点和站内跳转，确认未收录提案不进入产物或搜索索引。导航/主题改动增加桌面与窄屏浏览器验收；CI 独立执行内容测试、格式和静态构建，不发布。

文档脚本使用 Node 内置测试，重点保护效力分类、内容排除、引用处理、中文搜索与业务依赖隔离；不以只检查默认文字的测试代替浏览器交互。构建完成后按收录范围与重写规则逐一核对源文档和产物，拒绝缺页、重复映射和意外导出的页面。另用 HTML 解析器检查真实产物中的本地资源、章节锚点和部署前缀。仍须执行仓库文档链接、模块约定与差异检查。未修改业务前端时无需执行其全量测试与构建。

## 后端

从仓库根目录验证当前全部领域和平台隔离装配。领域边界变更必须执行两种配置。

```bash
mvn -f smart-manage-server/pom.xml verify
mvn -f smart-manage-server/pom.xml -Pplatform-only verify
```

发行使用 `clean verify`。CI 在两种装配下向平台编译输出放入模拟的废弃迁移，确认不带 clean 的增量构建会清除该文件。调整迁移资源打包时，还需对照源码和可执行 JAR 内所选模块的迁移文件，确认平台和本次装配的可选领域没有多余或缺失的脚本。

纯文档修改不要求执行 Maven。确认不影响测试代码的简单后端改动才可以仅执行 `mvn -f smart-manage-server/pom.xml compile`；影响安全、权限、事务或并发语义的改动不属于该例外。实体、Mapper、配置和迁移变更还必须确认相关代码能够正常编译。

`app` 的 `PersistenceModelContractTests` 随实际装配检查 Entity 表/主键/版本注解，并加载发行 classpath 中真实 MyBatis XML 命令及注解 Mapper，拒绝有写入映射却没有所属模块实体的实现；纯 SELECT 投影不强制建 Entity。测试包括缺失模型的拒绝反例，且发现的实体和写映射必须非空。JDBC 原生写入、每张表的完整建模及不存在版本字段的业务并发语义仍需评审和真实数据库测试，不能由该结构门禁代替。

模型文档规则见[后端架构](../architecture/backend.md#模型字段文档)。`ArchitectureContractTests` 使用实际装配的字节码检查 Form、VO、公共表单和响应载荷的中文类型及字段 `Schema.description`，覆盖 record 组件、嵌套数据模型和继承声明方，排除生成类型及无属性的嵌套反序列化器；无自有字段的继承模型仍检查类型说明；缺失类型说明、缺失字段说明和仅有标题的反例必须被拒绝。`EntityDocumentationContractTests` 从实际装配实体定位所属源码，使用 JDK 编译器的文档语法树检查类型及非静态字段的中文 Javadoc 正文（普通 `id` 字段允许使用 `ID`），拒绝缺失、仅作者、普通注释和英文占位说明。两项门禁随 Maven `verify` 执行，支持默认领域及 `platform-only` 装配；需要完整 JDK 和对应源码，不依赖应用启动或数据库。门禁检查文档存在性、实体字段 Javadoc 多行格式、字段说明末尾无句号及 Long 类型 id 字段直接使用 ID，包含空注释、单行注释、多余句号和主键修饰的拒绝反例；单位、枚举范围、动态结构与真实业务语义仍须评审，不能用补齐注解代替行为验证。

### 缓存管理与滑块挑战的 Redis 验证

修改缓存元信息或原始值预览时，用独立的本机 Redis 验证真实命令回复。以测试实例端口 16379 为例，执行以下命令。

```bash
mvn -f smart-manage-server/pom.xml -pl platform "-DsmartManage.testRedisPort=16379" "-Dtest=CachePreviewRedisTests,RedisCacheAccessorTests,SliderCaptchaRedisTests" test
```

`CachePreviewRedisTests` 只连接回环地址，在随机前缀下写入测试数据，结束后删除本次创建的键。未指定端口时跳过真实 Redis 测试。CI 在两种后端装配中分别提供独立 Redis 实例并运行这些测试。构建后执行 `pwsh -NoProfile -File scripts/verify-ci-artifacts.ps1 -Redis`，逐一核对平台 `*RedisTests.java` 对应的 Surefire 报告，缺失、零用例、跳过或失败均阻断作业。

修改滑块挑战保存、消费或限流计数逻辑时，同样使用独立的本机 Redis。`SliderCaptchaRedisTests` 用两个连接工厂验证跨实例校验失败后不能重试、并发提交只成功一次。另用随机测试键验证首次计数设置有效期、后续计数不续期、缺失有效期时保留计数并补设窗口。挑战使用随机 ID 和短时有效期，测试结束时删除计数键，未指定端口时跳过。

### Java 格式化与 IDE 对齐

Java 格式规则见[后端架构](../architecture/backend.md#java-代码格式)。修改 Java 源码后，开发人员与 Agent 从仓库根目录执行自动格式化，再执行只读检查：

```bash
mvn -f smart-manage-server/pom.xml spotless:apply
mvn -f smart-manage-server/pom.xml spotless:check checkstyle:check
```

`spotless:apply` 会修改匹配的手写生产和测试源码，执行后检查差异；不能只写提示词要求 Agent 模仿排版。`spotless:check` 检查排版与 import，`checkstyle:check` 检查控制语句大括号、局部变量及参数命名，具体范围见[后端架构](../architecture/backend.md#java-代码格式)。两个检查发现违规时失败，均不修改源码。默认装配与 `platform-only` 的 Maven `verify` 均已包含这两项检查；仅编译的简单改动例外仍须通过两项只读检查，不将自动修复绑定到 CI 或普通构建生命周期。

后端的 [.mvn 根目录标记](../../smart-manage-server/.mvn/README.md)用于定位共享配置。从后端目录或子模块目录执行 Maven 时仍使用同一套格式与语法树检查规则，不复制各模块的配置。

IDEA 使用支持 Eclipse JDT 的格式化插件，加载共享的 [eclipse-formatter.xml](../../smart-manage-server/config/java/eclipse-formatter.xml)，格式化引擎与父 POM 锁定的 Eclipse JDT 4.35 对齐，并将编辑器右边界设为 800。仅把 Eclipse 配置导入 IDEA 原生格式设置不能保证相同输出；需要使用同一引擎执行格式化，升级插件或引擎后重新与命令行结果比对。IDEA 的 import 分组与[仓库规则](../architecture/backend.md#java-代码格式)保持一致，关闭自动合并为通配 import；命令行检查作为最终依据。

调整格式配置、引擎版本或格式化步骤时，至少验证普通类、带注解的 record、链式调用、长签名、中文注释与 Javadoc、文本块和 import 的真实输出，并确认再次格式化无差异。格式变更不能破坏模型文档契约或混入业务行为调整。

## 前端

修改前端代码至少执行：

```bash
cd smart-manage-web
pnpm lint
pnpm format:check
pnpm test
pnpm build
```

`pnpm build` 自动执行 `scripts/build-audit.ts` 的产物检查：验证领域裁剪、页面/首页异步入口及输出目录、JS 依赖完整性，并防止图表与代码编辑器进入初始加载链。修改构建策略时分别以默认的当前全部领域和 `SMART_MANAGE_DOMAINS=sys` 构建，对比 `dist/.vite/build-report.json` 与 manifest 中典型页面的静态依赖闭包，不能只比较文件总数。CI 的当前装配与平台隔离两个前端配置均执行该检查；最终恢复默认选择并重新生成注册清单。

构建配置及脚本变更还需检查配置类型与脚本格式：

```bash
pnpm exec tsc -p tsconfig.node.json --noEmit
pnpm exec prettier --check vite.config.ts "scripts/build-*.ts"
```

图标资源生成入口为 `pnpm gen:icons`，输出 `src/domain/common/component/iconCatalog.generated.json`。修改图标依赖、生成器、资源协议或渲染器时，必须审查生成文件中的来源版本和名称全集，并连续生成两次确认 SHA-256 不变；生成文件只能由脚本维护。还需核对生成 JSON 的未压缩体积不超过 2 MiB、gzip 体积不超过 512 KiB，并通过图标目录、TwoTone 实例隔离、初始化零 SVG DOM、非法节点/外部引用拒绝及首次同步渲染测试。

`pnpm test` 包含页面框架的真实仓库扫描与正反例架构测试。门禁与独立命令共用 `scripts/page-framework-boundaries.mjs`，检查 `common/page` 的根文件/能力目录白名单、聚合与旧平铺入口以及页面族直接依赖；规则范围见[前端架构](../architecture/frontend.md)。测试不依赖 Git 历史或固定迁移基线，随现有前端 CI 执行。单独排查时运行：

```bash
pnpm verify:page-framework
```

`scripts/list-column-conventions.mjs` 使用 TypeScript AST 检查 `ListPage` 调用方的叶子列是否显式声明标准 `ellipsis`，并要求 `false` 属性前有中文业务原因注释。支持模板导入别名、同文件变量、数组展开、分组列、条件数组及 `useMemo`；不可解析的外部列变量或调用不当作通过。它不修改运行时列属性、不限制行高，也不判断自定义组件是否真正单行。真实仓库扫描与正反例随 `pnpm test` 执行，模块约定脚本复用同一检查；CUSTOM 和其他只读表格的接入及特殊渲染由代码审查与浏览器验收核对。单独排查运行 `node scripts/list-column-conventions.mjs`，脚本格式检查运行 `pnpm exec prettier --check "scripts/list-column-conventions*.mjs"`。

新增门禁脚本和测试的格式检查：

```bash
pnpm exec prettier --check "scripts/*page-framework*.mjs"
```

表格文本入口的公共选择样式和悬停规则由 `src/styles/tableLink.test.ts` 随 `pnpm test` 校验，覆盖原生按钮、Ant Design 链接按钮、禁用状态和工具栏隔离。真实悬停、拖选复制和键盘激活通过浏览器验收；按钮语义及接入方式见[前端页面指南](./frontend-page-guide.md#列表和命令)。

### 页面注册生成

在 `smart-manage-web` 目录执行。实际入口为 `package.json` 的 `gen:registry`，脚本为 `scripts/gen-registry.mjs`，输出为 `src/domain/common/registry/registry.gen.ts` 和 `applicationHomes.gen.ts`；`predev`、`prebuild` 也调用该生成器。

本地修改注册源后首次生成允许产生预期差异，必须审查并保留生成结果：

```bash
pnpm gen:registry
git diff -- src/domain/common/registry/registry.gen.ts src/domain/common/registry/applicationHomes.gen.ts
```

再次生成应相对首次结果没有新增差异。Windows 可比较两次生成后的文件哈希；这不会要求本地文件与 HEAD 相同：

```powershell
$registryFiles = @('src/domain/common/registry/registry.gen.ts', 'src/domain/common/registry/applicationHomes.gen.ts')
$registryFirstHash = (Get-FileHash -LiteralPath $registryFiles -Algorithm SHA256).Hash -join ','
pnpm gen:registry
if ($LASTEXITCODE -ne 0) { throw 'Registry generation failed' }
$registrySecondHash = (Get-FileHash -LiteralPath $registryFiles -Algorithm SHA256).Hash -join ','
if ($registryFirstHash -ne $registrySecondHash) { throw 'Registry generation is not stable' }
```

提交生成文件采用默认的当前全部领域；平台隔离验证时显式设为 `SMART_MANAGE_DOMAINS=sys`，验证后清除该变量并重新生成默认文件。两种选择均比较两个生成文件的连续生成哈希。

CI 在干净检出上执行 `pnpm build` 后，从仓库根目录核对 `dist/.vite/build-report.json` 的领域和已跟踪的生成文件。默认装配核对当前全部领域、两份注册表、`public/js/sm2.js` 和 `src/domain/common/component/iconCatalog.generated.json`。仅平台装配只允许 `sys`，核对两份与领域无关的生成文件，允许两份注册表随裁剪重建。按实际构建模式执行对应命令。

```powershell
pwsh -NoProfile -File scripts/verify-ci-artifacts.ps1 -Frontend current
pwsh -NoProfile -File scripts/verify-ci-artifacts.ps1 -Frontend platform-only
```

改变桌面页面注册后，在 `smart-manage-web` 执行 `pnpm gen:menu-pages`，核对并提交各领域随服务端交付的 `META-INF/smart-manage/menu-pages.json`。生成器按当前选择的领域加载真实注册项。前端测试逐项核对交付清单。空库验证使用清单检查预置内部菜单的功能归属与独立入口资格，并分别校验应用分组和页面菜单的权限归属。

生成文件只能通过生成命令维护，不得恢复文件、覆盖用户修改或手工编辑生成结果来满足检查。

ESLint 报错不得用注释跳过，也不得修改 `eslint.config.js` 降低规则。只有需要自动修复格式或用户明确要求时，才执行 `pnpm lint:fix` 或 `pnpm format`。

## Flyway 空库验证

运行前通过本机已有的安全凭据来源为当前进程提供 `PGPASSWORD`。脚本也接受显式传入的 `-DbPassword`，优先使用该参数。两者均缺失时会在建库前退出，不交互索取密码。不要把凭据写入脚本、命令历史或日志。CI 只在回环地址开放临时 PostgreSQL 容器端口，每次运行的不同装配各自使用临时测试值。

脚本通过父 POM 的 `baseline-postgres` 配置把进程环境中的凭据交给 Flyway 和 Surefire，Maven 参数不包含密码。此配置关闭测试报告中的系统属性输出，普通构建不启用。领域选择仍由 `domains/pom.xml` 的 `current-domains` 或 `platform-only` 控制。

准备好当前进程的数据库凭据后执行以下两种装配。

```powershell
pwsh -NoProfile -File scripts/verify-baseline.ps1
pwsh -NoProfile -File scripts/verify-baseline.ps1 -PlatformOnly
```

脚本默认从 PATH 查找 PostgreSQL Client 16，并在迁移前输出和校验 `psql` 版本；特殊本地安装可通过 `-PsqlPath` 显式指定可执行文件。脚本创建一个临时空数据库，通过项目锁定版本的 Flyway 从头到尾顺序执行一次当前全部迁移，校验版本、命名、checksum 和 `flyway_schema_history`，并在验证后清理。例如当前最新版本为 V30 时，此项验证执行的是一次 V1→V30 空库安装，不会把 V1～V29 分别作为起点重复执行 V1→V30、V2→V30 等升级组合。数据库结构、初始化数据、迁移顺序或脚本发生变化时必须执行此项验证。

临时库名使用随机 UUID，只在本次 CREATE 明确成功后清理；创建失败或结果不确定时不得执行 DROP。迁移失败与清理失败同时发生时保留原始验证异常并单独警告清理失败；仅清理失败时也以失败退出。

## 真实 PostgreSQL 验证

`scripts/verify-baseline.ps1` 默认验证当前全部领域，`-PlatformOnly` 选择平台隔离装配（后端 `platform-only`、前端 `sys`）。脚本以临时数据库运行 reactor 的全部 `*PostgresTests`；app 中的 `AssemblyMigrationPostgresTests` 在真实装配 classpath 发现领域声明、执行对应链并再次迁移，确认平台历史未改写、领域迁移声明与实际装配一致、历史表实际创建；Demo 专属数据由 Demo 模块内的 `DemoMigrationPostgresTests` 验证。`DomainFlywayMigrationPostgresTests` 用独立 schema 验证同号、平台增量、数据保留、启动失败、事务回滚、checksum 和乱序拒绝。管理员并发初始化通过真实 Mapper 和 PostgreSQL 触发器确认只写入一次，重启不覆盖。

双链机制测试不替代具体发行版本的带数据升级测试。今后每个数据库变更须按[正式发布与升级规则](./database.md#正式发布与升级规则)，为发行兼容策略明确声明的受支持旧版本准备结构与代表性数据，运行新增迁移，断言数据转换和业务不变量，再次迁移确认稳定。不维护或验证仅由 Flyway 迁移号推导、没有对应实际发布版本、长期支持版本或经确认真实环境基线的假定升级起点；不得修改旧脚本制造测试通过。

修改真实数据库测试保护的权限、凭据代际、事务、锁或并发行为时，即使没有迁移变更，也必须执行上节的 `scripts/verify-baseline.ps1`。脚本迁移临时数据库后，以实际测试数据库参数运行全部 `*PostgresTests`；配置入口以脚本为准，凭据不得写入文档或提交。

空库验证脚本在迁移后自动运行全部 `*PostgresTests`。凭据代际测试必须使用真实触发器、Mapper 和 Spring 事务，覆盖安全变化、普通资料变化、回滚、旧证明 CAS 及验证码消费后的并发变更；角色整体授权测试通过 `pg_blocking_pids` 观察真实锁等待，覆盖替换、清空、删除和失败回滚。普通 `mvn test` 跳过依赖 PostgreSQL 的测试，不能替代该门禁。

PostgreSQL 客户端、数据库服务或必要配置缺失时，此项记为未验证并说明原因；普通 `mvn test` 通过或测试被跳过不能算作此项通过。

### 调度首页统计性能回归

`SchedulerHomePerformancePostgresTests` 随上述空库验证脚本运行，仅允许脚本生成的 `smart_manage_verify_` 临时库。它使用真实迁移结构和 Mapper，写入 131,250 条窗口内日志，覆盖五种状态、跨月、两个空日期及 2 KiB 失败正文，另加时间边界外和长期 RUNNING 记录。测试完成后清理本次夹具，临时库由脚本清理；不得连接业务库或正式环境执行。

测试通过真实 Executor 检查每个 summary 请求仅执行一次趋势聚合、一次任务状态汇总和一次运行计数。任务总数与启用数必须来自同一条查询。检查返回对象类型，断言没有完整日志实体或重复查询。使用真实 `EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)` 断言只访问窗口内两个月分区，并对照只有时间下限的旧查询。统计日期沿用[业务时间约定](../architecture/backend.md#业务时间)，不引入下游项目的时间策略。

输出中的 `SCHEDULER_SQL`、`SCHEDULER_JDBC`、`SCHEDULER_MAPPER`、`SCHEDULER_SERVICE` 和 `SCHEDULER_HTTP` 分别记录 SQL 服务端执行、JDBC 完整取回及字段转换、真实 MyBatis 实体或投影映射、完整 Service 和回环 HTTP 请求耗时，每项区分首次与两次重复访问。HTTP 使用临时 Tomcat、真实 Spring MVC Controller、Service、Mapper 和 PostgreSQL，包含 JSON 响应取回，但不装配完整应用的登录鉴权、Redis、反向代理和浏览器；不能视为正式部署端到端耗时。SQL 的首次 EXPLAIN 在接口和取回测试之后执行，全部测试也都在夹具写入和 ANALYZE 后运行，不宣称磁盘冷缓存。

JDBC 字节数为非空字段转为 UTF-8 后的大小，不是协议流量或浏览器响应大小。旧明细对照保留原来的仅下限条件，因此比聚合窗口多取回一条排他上限处记录。测试使用直接 JDBC 连接而非生产连接池，不设置绝对毫秒或加速比例门限；验收依据是统计正确性、裁剪范围、查询次数和返回规模，性能数字用于当前机器观察。结果保存在 Maven Surefire 报告中；完整应用部署后的链路耗时仍需在目标环境另行验证。

## 浏览器验收

页面交互、布局或样式发生变化时，按受影响场景核对真实页面；纯文档修改不触发浏览器验收。记录操作与可见结果，涉及字号、滚动或布局时检查最终计算样式及同类页面，生命周期改动覆盖回显、只读和脏数据保护等相关路径。

使用当前环境可用的浏览器工具完成真实页面验收，必要时保持可见浏览器与持久会话，便于用户接续操作。登录需要验证码时由用户完成，不绕过登录保护；工具或运行环境不可用时如实标记未验证。

## 移动端验证边界

当前没有移动端运行工程，平台和技术栈尚未确定。只修改移动规范时执行文档链接、模块约定及规范站相关测试和构建，不创建空工程、伪造运行脚本或把桌面前端构建算作移动端验证。

未来实际开发时，先在本节登记真实客户端的锁定安装、静态检查、测试和构建命令，再按[场景验收基线](../mobile/README.md#场景验收基线)覆盖相关行为；变更服务端时叠加已有后端及数据风险门槛。查询乱序、缓存隔离及异步命令应有与所用框架匹配的行为测试，不能只检查提示文字或按钮存在。

浏览器窄屏只验证当前浏览器的布局，不证明触摸、软键盘、系统返回、前后台恢复或小程序兼容。手机浏览器使用已声明范围内的真实设备和浏览器验收；小程序在平台选定后补充宿主开发工具及真机验证。验收说明实际设备、宿主版本和已覆盖行为，不以“移动端通过”概括未覆盖的平台。

## CI 门禁

`.github/workflows/quality-gate.yml` 当前执行：

1. 模块约定脚本（含页面接入及文档链接）、领域装配目录夹具回归、文档检查器正反例、工作流安全策略及空库清理安全替身测试；
2. 默认当前领域及 `platform-only` 的后端 `mvn verify`；
3. 前端依赖锁定安装；
4. `pnpm lint`；
5. `pnpm format:check`；
6. `pnpm test`；
7. `pnpm build`；
8. 前端构建领域与生成文件同步检查；
9. PostgreSQL 16 上平台及完整业务发行的 Flyway 空库迁移。Ubuntu 作业优先使用已安装的 16 版客户端，缺失时才安装，通过 `-PsqlPath` 指定该版本；
10. 使用迁移完成后的真实权限目录执行代码权限一致性校验。
11. 使用迁移完成后的真实功能目录校验全部页面注册的 `featureKey`，并校验菜单与入口权限属于同一功能。
12. 独立文档入口锁定安装、内容边界测试、格式与静态构建/产物检查；不发布站点，不改变业务前端构建；
13. Windows 独立作业使用 PowerShell 7 执行空库替身测试、领域装配自测和部署密钥文件访问权限测试。

CI 固定验证当前仓库的默认装配与平台隔离装配，不包含具体业务领域名称。前端默认自动发现当前目录，后端分别使用默认 `current-domains` 与 `platform-only`。平台作业实际删除两端的可选领域目录。领域一致性门禁核对装配声明和前后端目录，声明不存在的领域会失败。无业务领域时两个入口都验证平台。接入与移除步骤见[新增与裁剪可选领域](./remove-demo.md)。

主分支保护属于 GitHub 仓库外部设置，需要由仓库管理员启用并要求质量门禁通过。

### Action 依赖与令牌权限

工作流中的外部 `uses` 必须固定完整的 40 位提交 SHA，行尾注释保留对应发布版本；质量验证在顶层显式声明 `permissions: { contents: read }`，当前所有作业均无需扩大权限。安全边界见[安全架构](../architecture/security.md#ci-供应链)。

Action 升级必须通过独立 PR：核对官方仓库的发布标签及其最终提交（附注标签须解引用到 commit），审查发布说明和执行入口变化，更新 SHA 与版本注释，再通过全部质量门禁。不得直接把引用恢复成标签或自动合并摘要更新；大版本升级还需核对运行时及 runner 兼容性。

工作流策略测试复用前端锁定的 Prettier YAML 解析器；先完成前端依赖安装，再从仓库根目录执行：

```bash
node --test scripts/workflow-security.test.mjs
```

该测试扫描全部工作流并按 YAML 结构检查完整 SHA 和显式只读权限，覆盖标签、动态引用、缺失权限、作业扩权及注释伪装的拒绝路径。质量门禁还校验主分支推送与 PR 触发、装配参数、实际构建步骤、Redis 端口与报告检查、Windows 测试及空库参数。当前工作流只使用外部仓库 Action，不允许 YAML 锚点、别名或合并键；未来确需其他调用形式或额外作业权限时，须先审查真实需求并同步调整该契约。

## 按风险增加验证

部署密钥生成工具修改时，在仓库根目录执行 `node --test scripts/generate-deployment-keys.test.mjs`，验证生成、权限和拒绝覆盖。公钥发布与登录页加密流程修改时，执行后端安全过滤器测试和前端真实登录脚本测试，并保持 CSP 摘要一致。

修改空库验证脚本的生命周期时，先运行 `pwsh -NoProfile -File scripts/verify-baseline.tests.ps1`，以函数替身验证随机库名、创建失败不清理、后续失败清理、清理失败不覆盖原始异常及成功路径；该测试不连接数据库，不能替代真实 Flyway 空库验证。预期失败场景可能留下非零退出码，自测只在全部断言通过后显式返回 0。

- 架构边界：架构测试或静态检查。
- Java 类型、包、注解、可见性和依赖边界：优先扩展 `ArchitectureContractTests`，不得新增 regex/import 源码扫描与其重复校验。
- 认证、权限和安全：优先用行为测试验证拒绝路径和副作用顺序，用 ArchUnit 验证注解、类型和依赖边界；源码扫描只保留无法结构化表达的少量机械约束。
- JetCache 远程缓存：缓存值包含项目自定义对象时，在所属模块使用当前实际 value encoder 编码一个非空、字段完整的真实返回值，以覆盖集合元素和嵌套对象的序列化能力；不因此强制统一缓存模型包、逐类登记白名单或新增全仓源码扫描。
- 状态、事务和乐观锁：覆盖成功、非法状态、过期版本和回滚。
- 文件存储：覆盖上传、授权下载、删除失败后的补偿。
- 前端生命周期：覆盖缓存失效、临时页签替换、只读状态和脏数据关闭。
- 请求错误：覆盖响应规范化、安全文案与反馈级别、Query 最终重试、共享 observer 所有权、跨查询去重及真实 reset/remove；使用 jsdom 中的真实 React/Ant Design Form 验证后台失败和资源拒绝不丢输入、阻断保存、transform 异常只提示一次。QueryFeedbackProvider 必须在 StrictMode 下带活跃查询验证 effect 重放与最终卸载；保存后刷新失败同时验证结果摘要和独立查询反馈。测试依赖仅用于开发，不进入生产包。
- 表单快照：验证失败/相同快照重试不重复灌值、成功新版本同步、Modal 同缓存记录关闭再开；`scripts/form-snapshot-contracts.test.mjs` 通过 AST 阻止模板调用方内联构造 initialValues（含条件表达式分支），并非通用深比较或变量数据流分析。查询恢复测试使用实际业务页面和 QueryClient 验证互斥查询、依赖查询不被 Retry 越过 enabled 手工触发。
- 生产部署：验证首页、登录页及错误响应实际包含 `Content-Security-Policy: frame-ancestors 'none'` 与 `X-Frame-Options: DENY`，并通过跨源 iframe 加载确认无法嵌入；同时验证 HTML `meta` CSP 对脚本和资源的限制、反向代理、敏感配置和被关闭的高风险入口。仓库模板测试不能替代部署后的响应与浏览器验收。

不设置机械覆盖率或测试数量目标。
