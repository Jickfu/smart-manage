# OpenAPI 开放平台

## 模块定位

OpenAPI 平台为外部系统提供独立于浏览器会话的服务到服务调用能力。一期包含第三方应用、凭据包、IP 访问策略、显式 API 版本目录、应用授权、报文签名与加密、调用日志、近 24 小时统计和 API 文档。

它不是动态接口生成平台。业务模块必须通过 `OpenApiOperationContributor` 在代码中显式注册操作，并通过 Flyway 发布对应版本元数据；禁止扫描 Controller 后自动写数据库。代码注册决定实际可执行路由，发布记录决定版本是否开放，两者不一致时默认拒绝调用。

API 文档列表点击 API 名称后，以独立只读页签中的单一文档画布连续展示接口基本信息、请求参数表、返回参数表、请求结构示例和返回结构示例，并在右侧提供章节锚点；基本信息使用带边框的键值详情表，常规字段双列并排，长内容独占一行，窄屏降为单列，以 `description` 作为唯一用途说明，不额外展示版本 `documentation` 自由文本。参数表由版本 JSON Schema 展开生成，嵌套属性显式标注层级，示例必须读取版本中显式发布的 JSON 数据，不能用 JSON Schema 冒充响应示例。不使用多个折叠编辑卡片。发布、下线仍是列表页命令，不在文档详情页内修改版本元数据。

列表按左侧领域、应用或功能限定范围，快速搜索 API 编码、名称或操作标识。展开过滤可选择发布状态，版本默认精确匹配，路径支持表头搜索。分页只取目录摘要，版本详情和导出按需读取 Schema、说明及示例。参数示例区分显式 JSON `null`、空字符串和未提供的值。

### 注册与发布

- 发布状态与代码注册状态分别展示。以操作标识查找当前装配的注册定义，同时核对 API 编码、版本、请求方法与路径。管理端、导出、试调和正式调用共用匹配规则。注册状态为 `MATCHED`、`MISSING` 或 `MISMATCH`，后两者给出原因。
- 只有匹配的版本可以发布和新增授权。可提前授权尚未开放的匹配版本，正式调用与业务试调均须已发布。失去提供方或配置不一致的版本仍可下线，既有授权保留，恢复匹配且重新开放时才可调用。
- 发布人员可查看已授权应用列表。普通查看人员须同时具备 API 文档和第三方应用的列表权限。清单只包含应用 ID、编码、名称和启停状态。每次下线确认前重新读取影响范围，包含当前停用的应用，读取失败应重试。

列表可以跨页多选 API 版本并通过“导出接入文档”下载一份 UTF-8 CommonMark 文档，直接交付调用方。超过 100 个版本时保留选择并禁用导出，减少至上限以内后恢复。文档先包含接入准备、固定签名请求头与基串、三种报文模式、GCM 信封与 AAD、完整 Result 解析、常见问题及支持三种模式的 Java 调用示例，再按所选版本输出业务接口。指南和独立客户端源码随平台资源打包，不依赖调用方访问仓库；真实地址和凭据通过独立渠道交付，不写入导出文件。客户端样例必须直接编译，并与服务端验签、AES/SM4 实现做互通测试。

后端必须按所选 ID 重新读取权威版本元数据，限制单次最多 100 个版本、文档最大 5 MB；前端不得使用当前页列表快照自行拼接文档。Markdown 通过模块内生成器构造 CommonMark AST，并使用同一组版本元数据按详情页顺序输出基本信息、请求参数表、返回参数表和请求/返回结构示例，不额外输出 `documentation`；JSON Schema 无法解析时必须阻断导出，禁止生成伪参数行。第三方库依赖不得扩散到 Controller 或业务查询逻辑。

## 管理端业务试调

- 业务试调是独立于 HMAC、nonce 和报文加密的管理端能力，第三方应用通过引用选择器从当前接口已授权应用中选择，请求 JSON 使用可编辑代码视图，响应数据使用只读代码视图；它只验证请求数据、发布状态、应用授权、代理身份及实际业务响应，不代表外部传输协议端到端验证成功。
- 入口必须同时具备 `sys:base:openapi-catalog:test` 权限，并由公开 Service 的类级 `@AdministratorOnly` 复核真实 `administrator` 身份；仅靠前端隐藏按钮或通配权限不能替代身份复核。
- API 提供模块必须在 `OpenApiOperation` 中显式注册试调处理器；未注册处理器的 API 默认禁止试调。请求示例由 API 版本迁移显式发布，不从 JSON Schema 猜测。
- 执行时必须选择已启用且已获授该 API 的第三方应用，并复用正式 OpenAPI 的已发布版本、代理用户、固定组织和应用授权校验。试调以该代理身份建立请求级上下文，不使用当前管理员的数据权限执行实际业务。
- 试调候选返回应用的 `id`、`version`、`number` 和 `name`。管理端 `POST /sys/base/openapi/catalog/test/execute` 必须随 `applicationId` 提交所选应用的 `applicationVersion`，服务端在建立代理上下文前核对版本。版本不一致时拒绝执行，请重新确认应用。管理端前后端须同步更新，外部 OpenAPI 协议不变。
- 手动刷新 API 文档列表或重试列表查询成功后，按发起请求时的目录、搜索条件、筛选、排序和分页核对发布记录。版本更新或记录从原页消失时，已打开的详情和试调页会重新读取该记录。记录未变时保留试调结果，等待期间切换查询条件或翻页不会被误判为记录消失。
- 仅已发布且可试调的版本读取应用候选。发布或下线后撤下旧响应，重新核对详情，失败时保留草稿并提供重试。即使另一工作台下线后由本地重新发布，也必须按新的发布记录版本读取候选。应用保存、启停或授权变更后，已打开的试调页重新读取候选，不能采用变更前的在途结果。
- 首次取得候选时，未编辑的表单默认选择第一项。已有请求草稿时由用户明确选择应用，选择前禁止执行。
- 刷新候选时保留请求文本和所选应用 ID，按最新候选展示名称与编码。应用变化时清除旧响应并提示重新选择，原应用失效时不自动改用其他应用。候选加载失败由试调页提示，不影响应用保存结果。失败期间撤下旧候选和响应，禁止执行，重试成功后重新核对。请求编辑或试调失败后也不保留上一轮响应。
- 请求 JSON 必须是对象，按表单解码后 `requestJson` 的 UTF-8 字节数计算，最多 64 KiB。操作日志只记录操作人、接口、结果与耗时，不保存请求或响应正文。试调响应只返回当前页面，不持久化为调用正文。

## 第三方应用

- `number` 是调用方稳定编码，全局唯一，首次保存后不可修改。新增默认停用。
- 列表批量统计当前有效凭据、7 天内到期凭据、授权总数、已发布且注册匹配的授权数。有效凭据须启用、未过期且与应用算法一致。最近使用时间取全部凭据的最后使用时间，包含现已停用或过期的凭据，无需查询调用日志。
- 详情返回授权操作标识及其对应的版本摘要。只读查看不加载授权选择器，打开选择器时按需加载目录树并分页查询候选。修改应用时按应用行锁和版本校验差量更新授权，未改变的授权保留原 ID 和创建信息。
- 接入检查复用应用详情权限，按已保存配置核验应用、代理用户、固定组织、任职关系、凭据和授权。检查不触发正式调用，外部连通性由第三方系统验证。
- 列表中的系统编码、系统名称、状态支持服务端列过滤。新增页始终保留“访问凭据”卡片，同时具有详情和凭据管理权限时在标题右侧提示“保存后再创建访问凭据”；首次保存前不显示创建凭据或凭据启停命令。有详情权限时首次保存后晋升到真实记录，按凭据管理权限显示命令。没有详情权限时保存成功后关闭新增页并刷新列表。
- 代理用户是可以正常登录的启用普通用户，但超级管理员不能作为代理用户。
- 固定组织必须启用、未封存，且代理用户必须任职于该组织。
- 外部请求只在当前线程建立代理身份，不创建登录会话，不继承代理用户的浏览器 Token，也不允许切换组织。
- 一期认证类型固定为 `HMAC_SHA256`；认证校验器保持独立组件，后续认证方式必须按真实需求扩展，不在一期建立空实现。
- 报文加密可以选择 `NONE`、`AES_256_GCM` 或 `SM4_GCM`。`NONE` 仍必须执行 HMAC-SHA256 签名、防重放、授权和代理身份校验，只是不使用加密信封；AES/SM4 模式的请求和响应都必须加密。
- IP 策略支持不限制、白名单和黑名单。地址来自受信代理边界解析结果，配置每行一个 IPv4/IPv6 地址或 CIDR；不接受主机名、zone ID、端口、通配符或地址范围。保存 CIDR 时规范化为网络地址。

## 凭据包

本节密钥由管理端创建凭据自动生成，与密码传输 SM2 密钥对不同；其数据库密文依赖部署级 SM4 密钥。生产初始化和平台密钥变更见[生产密钥生成与部署](../../development/production-keys.md)。

创建成功的一次性密钥只在展示弹框状态中保留，关闭或卸载时清除，不能作为 Mutation 返回值进入缓存。报文加密算法改动未保存时，须保存后再按新算法创建凭据。

每个凭据包包含稳定 `keyId` 和三份相互独立的随机密钥：

1. HMAC-SHA256 签名密钥，32 字节；
2. 请求报文加密密钥，AES 为 32 字节、SM4 为 16 字节；`NONE` 不生成；
3. 响应报文加密密钥，长度同请求密钥；`NONE` 不生成。

应用策略修改和凭据创建、启停使用同一应用行锁。创建时若生成材料所用算法与当前应用策略不一致，整次创建失败，需按新配置重新创建。切换算法前应先停用旧凭据。

签名密钥以及加密模式下的两份报文密钥只在创建成功后显示一次，以 Base64 交付；数据库只保存经部署级 `Sm4Cipher` 加密后的密文。列表和详情不得返回密钥、摘要或可逆材料。轮换通过创建新凭据、切换调用方、再停用旧凭据完成；调用日志中的凭据身份只记录 `keyId`，不得记录任何密钥或签名材料。

创建凭据弹框和一次性凭据弹框使用标准表单字段容器；一次性内容按只读字段展示并支持复制，关闭后清除页面持有的明文。凭据“最近使用”在 HMAC 验证和 nonce 消费成功后更新，即使后续应用授权拒绝也属于可信凭据已使用；伪造或重放请求不得推进时间。更新必须单调前进且不改变凭据业务版本，启停等旧编辑快照不得覆盖该字段。

## 请求协议

一期时间窗为服务器时间前后 300 秒，nonce 通过 Redis 原子消费并保留 10 分钟。请求头如下：

| 请求头 | 含义 |
| --- | --- |
| `X-Sm-Key-Id` | 凭据包 Key ID |
| `X-Sm-Timestamp` | Unix 秒时间戳 |
| `X-Sm-Nonce` | 每次请求唯一的 8～100 位字母数字及 `._-` 字符串 |
| `X-Sm-Request-Id` | 调用方请求标识，规则同 nonce；所有模式都必须纳入 HMAC 覆盖 |
| `Content-Type` | 固定为 `application/json`，不接受参数或其他等价写法 |
| `Content-Digest` | `sha-256=:Base64(SHA-256(原始请求体)):` |
| `Signature-Input` | 固定 RFC 9421 签名参数；不接受旧版私有格式 |
| `Signature` | `sm1=:Base64(HMAC-SHA256(签名基串)):` |

固定 `Signature-Input` 为：

```text
sm1=("@method" "@path" "@query" "content-type" "content-digest" "x-sm-key-id" "x-sm-timestamp" "x-sm-nonce" "x-sm-request-id");created={timestamp};keyid="{keyId}";nonce="{nonce}";alg="hmac-sha256"
```

签名基串由 RFC 9421 实现按 Structured Fields 和组件规范化规则构造。HTTP 方法保留请求中的原始大小写，标准 `POST` 请求必须签为大写；路径使用目录中发布的 `/openapi/...`，不含域名、部署 context path 和查询串。默认完整 URL 包含 `/smart-manage-api` 前缀，但签名和 AAD 路径不包含此前缀：

```text
"@method": POST
"@path": /openapi/sys/base/basic-data/v1/items/query
"@query": ?
"content-type": application/json
"content-digest": {Content-Digest}
"x-sm-key-id": {keyId}
"x-sm-timestamp": {timestamp}
"x-sm-nonce": {nonce}
"x-sm-request-id": {requestId}
"@signature-params": {Signature-Input 去掉 sm1= 前缀}
```

`@query` 覆盖包含前导 `?` 的原始查询串，不进行解码、参数排序或重新编码；请求没有查询串时固定签为 `?`。签名覆盖传输中的原始请求体：AES/SM4 模式为加密信封字节，`NONE` 模式为直接发送的业务 JSON 字节。调用方必须在序列化后计算摘要和签名，发送前不得再次格式化 JSON。`x-sm-request-id` 的签名值必须取实际发送的请求头，不能改用 nonce；三种模式只修改该头都必须在 nonce 消费和业务分发之前验签失败。GCM AAD 继续绑定相同 requestId，但不能代替公共 HMAC 保护。

服务端只接受一个标签为 `sm1` 的签名，并严格要求上述覆盖组件、顺序和 `created`、`keyid`、`nonce`、`alg` 参数及其顺序。`created`、`keyid`、`nonce` 必须分别与对应请求头一致；不提供旧版小写方法签名或缺少 nonce 元数据参数的兼容路径。

### 客户端签名示例

下面的 Python 示例只构造当前固定配置的请求头。`raw_body` 必须是最终发送的字节，`signing_secret` 是凭据包签名密钥 Base64 解码后的 32 字节；加密模式应先构造带相同 requestId 的 GCM 信封。keyId、nonce 和 requestId 必须符合上述字符规则，method、path、query 与实际 HTTP 请求保持一致。

```python
import base64
import hashlib
import hmac

def signature_headers(raw_body, signing_secret, method, path, query,
                      key_id, timestamp, nonce, request_id):
    digest = "sha-256=:" + base64.b64encode(hashlib.sha256(raw_body).digest()).decode("ascii") + ":"
    components = [
        ("@method", method), ("@path", path), ("@query", query),
        ("content-type", "application/json"), ("content-digest", digest),
        ("x-sm-key-id", key_id), ("x-sm-timestamp", str(timestamp)),
        ("x-sm-nonce", nonce), ("x-sm-request-id", request_id),
    ]
    covered = " ".join('"' + name + '"' for name, value in components)
    parameters = (f'({covered});created={timestamp};keyid="{key_id}";'
                  f'nonce="{nonce}";alg="hmac-sha256"')
    signature_base = "\n".join('"' + name + '": ' + value for name, value in components)
    signature_base += '\n"@signature-params": ' + parameters
    signature = base64.b64encode(hmac.digest(signing_secret, signature_base.encode("utf-8"), "sha256")).decode("ascii")
    return {
        "Content-Type": "application/json", "Content-Digest": digest,
        "X-Sm-Key-Id": key_id, "X-Sm-Timestamp": str(timestamp),
        "X-Sm-Nonce": nonce, "X-Sm-Request-Id": request_id,
        "Signature-Input": "sm1=" + parameters, "Signature": "sm1=:" + signature + ":",
    }
```

### 签名格式升级

补齐 requestId 覆盖后，服务端拒绝所有缺少 `x-sm-request-id` 的旧签名，包括 AES/SM4 模式；这是共用认证协议的安全升级，不改变业务 API 路径、业务 JSON 或凭据。部署前须清点所有调用方，同步更新其固定 `Signature-Input` 及签名基串，在测试环境分别验证三种模式，再协调客户端与服务端切换。旧客户端访问升级后的服务端会收到认证失败，不能通过接受旧覆盖列表降级兼容；回滚须同步回滚双方，且会重新暴露旧协议的 requestId 完整性缺口。

## 加密信封

请求体及成功认证后的响应数据使用同一信封：

```json
{
  "version": "1",
  "algorithm": "AES-256-GCM",
  "keyId": "sm_xxx",
  "iv": "Base64(12字节随机IV)",
  "ciphertext": "Base64(密文，不含认证标签)",
  "tag": "Base64(16字节认证标签)"
}
```

每次加密必须生成新的 12 字节 IV。GCM AAD 是以下字段按固定顺序拼接的 UTF-8 文本：

```text
version={version}
algorithm={algorithm}
keyId={keyId}
direction={request|response}
method={大写HTTP方法}
path={请求路径}
query={包含前导 ? 的原始查询串；无查询串时为 ?}
created={timestamp}
nonce={nonce}
requestId={requestId}
```

Controller 的正常 `Result<T>` 完整序列化后作为响应加密明文，外层再返回 `Result<OpenApiEncryptedPayload>`。因此业务成功和业务失败都位于加密响应中；在可信凭据尚未建立前的路由、认证、大小限制或协议错误使用不包含敏感细节的普通 `Result`。

## 处理顺序

```text
路由与大小限制
  -> Key ID / 应用 / 凭据 / IP / 时间窗
  -> 原始密文摘要与 HMAC
  -> Redis nonce 原子消费
  -> 发布状态与应用授权
  -> 请求 GCM 解密
  -> 代理用户与固定组织上下文
  -> 业务 Controller
  -> 完整 Result<T> GCM 加密
  -> 调用审计
```

在线调用日志的 `request_id` 和 `trace_id` 分别建立索引，支持按任一完整标识检索。调用日志按 `request_time` 月度分区，在线默认保留 180 天、含在线期总共默认保留 730 天，并接入[系统日志生命周期](../../architecture/log-lifecycle.md)。业务报文的采集边界及脱敏规则见下节；不记录任何密钥、签名材料或原始请求头。

## 调用监控与正文

- 第三方应用或 API 文档列表选中一项后，可通过“调用记录”打开已有的调用监控菜单。入口要求目标菜单及调用监控查看权限，分别按 `applicationId` 或 `operationKey` 精确限定，保留默认近 30 天时间范围。关联条件可单独移除。重新跳转替换范围，普通切换页签保留筛选。
- 列表与全局近 24 小时统计独立加载。汇总先按应用分组，再按总请求数计算平均耗时。无法识别应用的请求仍计入调用次数和耗时，活跃应用数排除空 ID。管理端统计接口默认只返回 `summary`，显式指定 `includeOperations=true` 时额外返回分接口统计。
- 只有服务端完成成功响应写出才记录成功。认证失败、访问或协议拒绝、业务失败和系统失败分别记录。响应处理异常及数据库、系统、外部服务等错误计入系统失败。未成功写出的响应不作为已发送正文记录。

为了支持调用排障，仅在请求通过 HMAC 验证、防重放、API 授权和必要的 GCM 解密后，采集业务请求 JSON。响应采集实际出站、报文加密之前的完整 Result 字节，包括业务成功和业务失败；不得重新序列化原始业务对象，绕过已有 `@Masked` 出站边界。认证失败、授权拒绝和解密失败不保存请求正文；历史记录不回填或猜测正文。

正文使用模块内专用的递归 JSON 脱敏器，完整解析后先清除凭据及敏感字段，再限长。字段名须按大小写和常见分隔符归一化，覆盖嵌套对象、数组、字符串化 JSON、headers 形字段中的密码、Token、验证码、私钥、API Key、请求/响应加密密钥和签名材料；手机号、邮箱、身份证、银行卡等常见隐私字段也必须清除，不继承代理用户的敏感信息明文权限。无法解析或无法安全处理的内容不保存原文，脱敏采集失败不得覆盖已经形成的业务响应。

请求和响应正文各最多保存 16 KiB UTF-8 字节，按完整 Unicode 码点截断并保存独立截断标志。脱敏及展示不得丢失非敏感 JSON 数值的精度，前端查看和复制保留服务端诊断原文，不再次解析重写。截断仅影响诊断副本，不改变实际业务请求和响应。正文随调用记录一起分区、转储和清理，在线与历史父表必须保持字段一致，不建立第二份独立保留的正文表。

列表仅投影元数据，不查询或返回正文；详情沿用调用监控查看权限，通过 ID 和请求时间定位，只返回已经脱敏的诊断副本。请求/响应使用只读代码视图，显式提示截断或未采集，禁止把没有记录的内容显示为伪造的空 JSON。

### 数据库产品基线

当前尚未正式发布，OpenAPI 数据库变更直接纳入 V1/V2 产品基线，不保留独立的 V3/V4。V1 为在线、历史日志父表及初始月度分区定义可空正文、默认 `false` 的截断标志和 16 KiB 字节约束，保持整月 DETACH/ATTACH 归档兼容；V1 还为按操作标识反查授权应用建立联合索引。V2 初始化包含 `categoryName` 的基础资料响应目录与示例，末级资料路径只含自身及上级资料，不包含分类。业务接口载荷不变。

已有开发库的基线兼容性及正式发布后的升级规则见[数据库开发](../../development/database.md)。

## 一期 API

`POST /openapi/sys/base/basic-data/v1/items/query`

- `operationKey`: `sys.basicData.items.queryByCategory`
- API 编码：`sys.basic-data.items`
- 版本：`v1`
- 解密后的请求：`{"categoryNumber":"分类编码"}`
- 解密后的响应：分类编码、分类名称，以及 `number`、`name`、`parentNumber`、`numberPath`、`namePath`。
- 只返回分类及全部祖先均启用的叶子资料，不暴露内部数据库主键。

## 验收基线

- 浏览器非安全方法继续要求合法 Origin；`/openapi/**` 不要求 Origin，但没有完整签名、加密和授权时必须拒绝。
- AES-256-GCM 与 SM4-GCM 均能往返解密；密文、标签、路径或查询串 AAD 任一变化必须失败。
- 请求摘要、查询串、`Content-Type`、`X-Sm-Request-Id` 或签名变化必须失败；三种模式一致，且 requestId 验签失败不得消费 nonce、进入授权或建立代理上下文。同一 `keyId + nonce` 只能成功消费一次。
- 非标准 Structured Fields、额外或缺失签名、覆盖组件/参数变化、旧版小写方法签名或缺少 nonce 元数据参数必须失败。
- 停用应用、停用/过期凭据、下线版本、未授权操作、不可用代理身份或不匹配 IP 均默认拒绝。
- 管理接口不返回任何历史密钥；一次性凭据关闭后不能再次读取。
- 首个基础资料 API 的有效叶子语义与内部业务选项接口一致。

调用监控的近 24 小时调用、成功、平均耗时和活跃应用统计显示在表格独立提示区，不与命令按钮混排，也不放入筛选摘要。快速搜索按完整 Request ID 或 Trace ID 精确定位，同时保留其他条件。列表支持请求时间、系统编码、结果、操作标识、Request ID、Trace ID、客户端 IP、Key ID、业务码和耗时的服务端列过滤，高频展开区展示请求时间、系统编码和结果；统计仍表示全局近 24 小时口径，不随列表过滤改变。

请求时间作为记录入口，打开独立只读工作台页签。详情通过 ID 和请求时间共同定位，按秒区间兼容公共 JSON 时间精度并保留数据库分区裁剪；日志已清理或时间不匹配时返回不存在，不从其他分区猜测记录。
