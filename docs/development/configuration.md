# 环境与配置

## 关于产品与构建版本

“关于产品”显示前端、后端各自的版本号。前端版本来自 `smart-manage-web/package.json` 的 `version`，后端版本来自 `smart-manage-server/pom.xml` 的项目 `version`；正式发布时人工维护，构建不会自动递增版本。

前端 Vite 启动／构建时读取版本并注入产物。后端通过 Maven 资源过滤，将 `@project.version@` 写入 `META-INF/build-info.properties`，Spring Boot 通过 `BuildProperties` 读取。IDEA 按 Maven 项目导入后，普通构建与 `mvn package` 使用同一份资源过滤配置，无需额外配置启动前任务。修改 POM 后需同步 Maven 项目并重新构建；修改前端版本后需重新启动开发服务或构建。

后端 `GET /sys/base/product/version` 沿用全局登录校验、返回 `no-store`，仅提供当前响应实例的版本。版本资源缺失或未正确处理时显示“版本不可用”。

上游默认构建产物为 `smart-manage-server/app/target/smart-manage-server.jar`，版本变化不改变文件名，systemd 可以保持固定启动路径。衍生项目需要使用自己的 JAR 名称时，直接修改 `smart-manage-server/app/pom.xml` 的 `finalName`，并同步部署脚本和服务配置中的启动路径；产物名称不属于架构门禁。根 `pom.xml` 只负责父配置和 reactor 构建，`app` 才是唯一可运行模块。

## 项目配置命名空间

Spring Boot、Sa-Token、MyBatis-Plus、JetCache 等框架或第三方组件继续使用各自原生配置前缀。项目自定义配置统一放在 `smart-manage` 下，并以架构层级作为第一级命名空间：

```yaml
smart-manage:
  infrastructure: # 第三方技术、外部设施和技术适配
  system:         # 跨领域共享的系统内核与平台能力
  domain:         # 具有独立业务生命周期的领域配置
    sys:          # 系统管理业务领域
```

领域配置必须在 `domain` 下先声明具体领域，再按真实所有者细分应用或模块，例如监控配置使用 `smart-manage.domain.sys.monitor`。配置按能力所有权而不是读取类的位置归属，禁止在 `smart-manage` 下新增 `monitor`、`security` 等绕过架构层级的一级节点。该约束由 `SmartManageConfigurationNamespaceTests` 对所有内置环境配置执行自动化校验。

## 公共配置与环境配置

`application.yml` 只维护不随部署环境变化的应用身份、固定协议和架构约束，例如应用名、Profile 选择入口、JSON 规则、Flyway 安全策略、静态资源寻址、Quartz 存储结构、API context path、MyBatis-Plus 规则以及认证凭据读取方式。

端口、容量、超时、连接池、线程池、文件大小限制、缓存规模、日志留存、会话时长、密码计算成本、实例身份和监控频率等具有部署属性的配置必须放在 `application-{profile}.yml` 或外部配置中。不同环境当前取值相同也不能作为上移到公共配置的理由；内置环境文件同时承担开源部署模板和配置契约的职责，允许存在有意义的重复。

环境变量继续负责具体部署实例的覆盖。是否归入环境文件按配置语义判断，不按当前值是否重复判断。`SmartManageConfigurationNamespaceTests` 同时防止已识别的环境配置重新进入公共文件。

出站 HTTP 的连接超时、请求超时与 `smart-manage.infrastructure.http.max-response-bytes` 均属环境容量配置；内置环境默认响应上限为 8388608 字节，可由外部 YAML 或 `SMART_MANAGE_INFRASTRUCTURE_HTTP_MAX_RESPONSE_BYTES` 覆盖，必须为 1～2147483647。上限保护聚合响应大小，不代表并发内存预算或解压后正文限制；当前客户端不自动解压内容。超限拒绝不会自动重试。

## 修改 API context path

后端 context path、浏览器 API 前缀和部署代理分别属于后端、前端与部署层。默认均使用 `/smart-manage-api`，当前开发代理和 Nginx 示例保留原请求路径，因此三者应保持一致；它们不是项目目录名、前端页面基路径或应用身份，修改时不需要重命名项目。

### 配置入口与修改步骤

以改为 `/custom/api` 为例：

| 层次 | 需要配置的位置 | 配置方式 |
| --- | --- | --- |
| 后端 | [`application.yml`](../../smart-manage-server/app/src/main/resources/application.yml) 的 `server.servlet.context-path` | 推荐使用外部 YAML 同名属性或环境变量 `SERVER_SERVLET_CONTEXT_PATH=/custom/api`；衍生项目改变默认值时才修改仓库配置 |
| 前端 | [`smart-manage-web/.env`](../../smart-manage-web/.env) 的 `VITE_API_BASE_PATH` | 本机可在 `smart-manage-web/.env.local` 写入 `VITE_API_BASE_PATH=/custom/api`；构建环境也可直接提供同名环境变量。两个 local env 文件模式已被 Git 忽略 |
| 生产代理 | 部署环境中的 Nginx 配置，参考 [`smart-manage.conf.example`](../../deploy/nginx/smart-manage.conf.example) | 将 `location` 改为 `/custom/api/`，保持 `proxy_pass` 不带 URI，以保留完整请求路径 |
| 生产内部地址 | `SMART_MANAGE_INTERNAL_BASE_URL`，入口见 [`application-prod.yml`](../../smart-manage-server/app/src/main/resources/application-prod.yml) | 显式提供包含新路径的完整内部 HTTPS 地址，例如 `https://node.example.com:9443/custom/api`；每个节点必须可被其他实例直接访问 |

前端变量是**开发启动／构建时配置**，不是浏览器运行时配置：修改后重启开发服务器，生产环境重新构建并部署整个 `dist`。仅在运行 Nginx 时设置变量不会修改已构建的前端。路径必须非空、以 `/` 开头且不带尾斜杠，路径段支持字母、数字、`_`、`-`，支持 `/custom/api` 这样的多级前缀；Vite 启动和构建会拒绝非法配置。

Axios 请求、界面配置图片、独立登录页与 Vite 开发代理均读取这一项前端变量，无需逐文件修改。登录页源码位于 [`smart-manage-web/login.html`](../../smart-manage-web/login.html)，通过 Vite 多 HTML 入口生成，发布路径仍是 `/login.html`，没有并入 React 路由。API 前缀替换发生在 meta 标签中，固定的内联脚本读取该值；改前缀不需要重新计算 CSP 摘要，修改脚本本身仍需同步摘要并通过测试。

[`application-dev.yml`](../../smart-manage-server/app/src/main/resources/application-dev.yml) 和 [`application-test.yml`](../../smart-manage-server/app/src/main/resources/application-test.yml) 的本机内部地址默认引用 `server.port` 和 `server.servlet.context-path`，无需重复修改。若已显式提供 `SMART_MANAGE_INTERNAL_BASE_URL`，仍以该完整地址为准，需要同步更新。生产环境继续强制显式提供内部地址，不从本机监听地址推导跨节点可达地址。

### 仍需单独维护的内容

- **部署代理和生产内部地址**：Nginx 不自动读取 Spring 或 Vite 配置，生产节点的主机名、协议和端口也不能从浏览器地址推导；保留上表两个部署入口。
- **开发后端端口**变更时，同步更新 [`vite.config.ts`](../../smart-manage-web/vite.config.ts) 的 `apiProxyTarget`。`pnpm dev` 和 `pnpm preview` 当前共用 Vite 的 API 代理。直接部署静态 `dist` 时由部署层配置转发。
- **衍生项目的默认说明**：改变仓库默认值时，更新 [README 快速开始](../../README.md#快速开始)中的后端、Swagger UI、Scalar 和开发代理示例；单个环境覆盖无需改动上游默认示例。
- **外部调用方**：检查衍生项目新增的客户端、网关规则及保存的完整接口地址。这些由各调用方维护，不能通过本项目配置自动修改。

不需要修改后端 Mock 测试的路径样例；这些测试不加载部署前缀。安全测试应保留非空 context path 场景，URI 与 `setContextPath` 保持一致。前端图片补齐测试已读取配置，完整 URL 的透传样例也无需随部署改名。

不要直接删除浏览器 API 前缀或用 Vite 的 `base` 替代它：`base` 表示前端资源基路径，页面地址不能推导独立后端路径。后端可通过外部配置将 `server.servlet.context-path` 设为空字符串，但如果采用根路径后端，部署代理必须另行明确将非空的浏览器 API 前缀映射到后端根路径；当前代理模板不提供这种重写，不能仅清空一个配置就完成迁移。浏览器连接继续保持同源，不因引入变量而改为任意跨域 API 地址。

实际修改后的检查按[质量验证](./verification.md)执行，覆盖登录、会话请求、图片地址、代理转发和跨实例内部调用。可从仓库根目录运行 `rg -n --hidden -g '!.git/**' '/smart-manage-api'` 排查残余默认值，但不要全局替换源码目录链接或独立测试样例。

## 环境划分

| Profile | 用途 | 主要配置来源 |
| --- | --- | --- |
| `dev` | IDEA 和个人电脑开发运行 | 内置 `application-dev.yml` 加本机外部覆盖 |
| `test` | 共享测试服务器 | 内置 `application-test.yml` 加服务器外部覆盖 |
| `prod` | 生产部署 | 内置公共与生产模板，加服务器外部覆盖；外部两个文件均非必须同时存在 |

## 本机开发

项目默认激活 `dev`。仓库已跟踪 `smart-manage-server/app/src/main/resources/application-dev.yml`，它是公开开发模板；直接启动方式见 [README](../../README.md#快速开始)。`dev` 不继承 `test`。

数据库连接可直接用 `SMART_MANAGE_DB_URL`、`SMART_MANAGE_DB_USERNAME`、`SMART_MANAGE_DB_PASSWORD` 覆盖。Redis 有两套连接配置。内置 `test` 和 `prod` 模板已将两处连接都绑定到 `SMART_MANAGE_REDIS_*`，内置 `dev` 模板直接写入属性值，单独设置这些变量不会覆盖开发配置。

本机可在仓库外的专用目录创建 `application-dev.yml`，用同一组变量覆盖 Spring Data Redis 和 JetCache。启动进程通过 `SPRING_CONFIG_ADDITIONAL_LOCATION` 指向该目录（例如 `file:/opt/smart-manage-local/`，保留结尾的 `/`），并从私有环境注入 `SMART_MANAGE_REDIS_PASSWORD`。

```yaml
spring:
  data:
    redis:
      host: ${SMART_MANAGE_REDIS_HOST:127.0.0.1}
      port: ${SMART_MANAGE_REDIS_PORT:6379}
      password: ${SMART_MANAGE_REDIS_PASSWORD}
      database: ${SMART_MANAGE_REDIS_DATABASE:1}
jetcache:
  remote:
    default:
      host: ${SMART_MANAGE_REDIS_HOST:127.0.0.1}
      port: ${SMART_MANAGE_REDIS_PORT:6379}
      password: ${SMART_MANAGE_REDIS_PASSWORD}
      database: ${SMART_MANAGE_REDIS_DATABASE:1}
```

启动前用本机 Redis 客户端核对地址、端口、认证和库号。启动后分别检查登录会话和系统参数等应用缓存，避免只验证其中一套连接。真实连接信息不得写入受跟踪文件。

## 管理员首次初始化

Flyway 只创建账号 `administrator` 和不可登录的空密码标记。首次启动自动生成至少 20 位且不短于配置最小长度的安全随机临时密码，通过统一密码策略后执行一次数据库条件更新，并保留首次强制改密。明文只写入 `administrator-initial-password.txt`：IDEA 启动时文件位于 Run Configuration 的 Working directory，运行打包后的 JAR 时文件位于 JAR 同级目录。日志只输出文件绝对路径，不输出密码。

文件创建后权限限制为当前运行用户读写；运维人员读取密码后必须删除。数据库仍为空密码但文件已存在时会复用文件内容，以覆盖文件已落盘但数据库更新前进程退出的恢复场景。多个实例共享同一运行目录时复用同一文件；运行目录不同时各自生成，未赢得数据库条件更新的实例会删除自己的无效文件。初始化完成后的启动不再生成或覆盖文件及数据库凭据。正常改密、重置走现有用户能力。

## 共享测试环境与可选环境变量

`application-test.yml` 用于共享测试环境。`${NAME:default}` 表示允许服务器外部配置或环境变量覆盖，
不是要求必须使用操作系统环境变量。保留这些占位符可供 CI、临时启动和不同测试服务器复用。

| 环境变量 | 用途 |
| --- | --- |
| `SMART_MANAGE_DB_URL` | PostgreSQL JDBC 地址 |
| `SMART_MANAGE_DB_USERNAME` | PostgreSQL 用户名 |
| `SMART_MANAGE_DB_PASSWORD` | PostgreSQL 密码 |
| `SMART_MANAGE_REDIS_HOST` | Redis 地址 |
| `SMART_MANAGE_REDIS_PORT` | Redis 端口 |
| `SMART_MANAGE_REDIS_PASSWORD` | Redis 密码 |
| `SMART_MANAGE_REDIS_DATABASE` | Redis 数据库编号 |
| `SMART_MANAGE_SM4_KEY` | 服务端敏感配置加密密钥，Base64 编码后必须解码为 16 字节 |
| `SMART_MANAGE_SM2_PRIVATE_KEY` | SM2 私钥 |
| `SMART_MANAGE_SM2_PUBLIC_KEY` | SM2 公钥 |
| `SMART_MANAGE_INSTANCE_ID` | 集群内唯一的应用实例 ID，例如 `instance1`、`instance2` |
| `SMART_MANAGE_HOST_ID` | 可选的运行主机稳定标识；同一 OS Host 上的多个实例必须一致，缺省使用 hostname |
| `SMART_MANAGE_MONITOR_RETENTION_DAYS` | 内建监控历史保留天数，默认 7 天 |
| `SMART_MANAGE_INTERNAL_BASE_URL` | 当前实例供其他应用实例定向调用的内部基础地址 |
| `SMART_MANAGE_TRUSTED_PROXY_CIDRS` | 允许提供转发头的受信代理网段 |

开发环境还支持 `SMART_MANAGE_DRUID_USERNAME` 和 `SMART_MANAGE_DRUID_PASSWORD` 配置 Druid 监控登录。

## 文件存储配置

文件存储配置只由数据库 `t_sys_file_config` 管理，通过管理端“存储配置”页面维护，不提供 YAML 或环境变量覆盖入口。Flyway 基线初始化 Local 存储，默认目录为 `./smfiles/`；配置记录缺失或 Local 目录为空时，文件存储操作明确报错，不使用代码兜底目录。配置记录缺失时，管理员仍可通过存储配置页面补建。

相对目录按 Java 进程的工作目录解析，不自动定位到 JAR 所在目录。仓库已忽略从根目录、`smart-manage-server/` 或 `smart-manage-server/app/` 启动时产生的默认 `smfiles/` 和本地外部配置 `application*.yml`（含同级 `config/` 下的覆盖文件，保留 `*.example.yml` 样例）。自定义附件和敏感配置目录应放在仓库外。使用 Local 时必须固定启动工作目录，保证存储目录可写；单实例生产还须将目录持久化并纳入备份。多实例必须在存储配置页面设置所有实例可访问的 S3 或 FTP 存储，具体要求见[部署与多实例架构](../architecture/deployment.md#文件与对象存储)。

管理员可在“存储配置”查看当前生效位置和切换限制。存在未清理的附件或文件制品时，仅可调整凭据等不影响存储位置的选项，待删除记录也会阻止切换。最终以保存事务校验为准，系统不会自动搬迁已有文件。FTP 密码或 S3 Secret Key 留空或只含空白时保留原值，填写有效新值时保留其中的首尾空格。S3 Endpoint 应填写完整的 HTTP(S) 地址，不得包含凭据、查询参数或片段。

检查操作只使用当前表单，不保存配置、不创建文件或目录。测试 FTP、S3 时须重新输入密码或访问密钥，系统不会将已保存的秘密发送到草稿地址。检查通过后仍需核实实际上传和下载权限。

| 存储类型 | 检查范围 |
| --- | --- |
| Local | 检查服务进程对目录的读写和进入权限。目录尚不存在时检查最近的已有上级目录。 |
| FTP | 检查登录、二进制模式和目标目录访问，不测试文件传输。绝对目录从服务端根目录解析，相对目录从登录目录解析。仅上传时按需创建目录。连接超时 5 秒，控制通道读取超时 10 秒，数据通道读取超时 30 秒。 |
| S3 / MinIO | 独立客户端执行一次 `HeadBucket`，总超时 10 秒。该检查需要存储桶级访问权限，不验证对象读写和预签名下载。 |

## 生产环境

### Profile 选择与配置叠加

仓库内 `application.yml` 默认选择 `dev`。**仅放置 `config/application-prod.yml` 不会激活 `prod`。** 以下两种方式任选其一，均以 `/opt/smart-manage/node-a` 为进程工作目录，生产覆盖项放在该目录下的 `config/application-prod.yml`。启动前先备齐下文的[部署材料与必要配置](#部署材料与必要配置)。

**方式一**　在通用配置 `config/application.yml` 中激活生产环境，再从实例目录启动。

```yaml
spring:
  profiles:
    active: prod
```

```sh
cd /opt/smart-manage/node-a && java -jar smart-manage-server.jar
```

**方式二**　在启动命令中激活生产环境，可省略外部通用配置。

```sh
cd /opt/smart-manage/node-a && java -jar smart-manage-server.jar --spring.profiles.active=prod
```

若由服务环境提供 `SPRING_PROFILES_ACTIVE=prod`，可省略命令行的 Profile 参数。启动后核对日志中的活动 Profile 为 `prod`。

激活后按以下顺序叠加配置，后者覆盖同名属性。

1. JAR 内 `application.yml`：公共协议与架构配置；
2. JAR 内 `application-prod.yml`：生产策略与环境模板；
3. 工作目录下外部 `application.yml` 或 `config/application.yml`；
4. 工作目录下外部 `application-prod.yml` 或 `config/application-prod.yml`；
5. 操作系统环境变量、JVM 系统属性和命令行参数等更高优先级来源。

外部文件只需填写实际覆盖项，无需复制公共模板。未覆盖的必填占位符必须通过其他部署来源提供。

默认外部查找位置基于**进程工作目录**，不会自动追随 JAR 路径；systemd 的 `WorkingDirectory` 应固定为对应实例目录。从其他目录启动时，可通过 `--spring.config.additional-location=file:/opt/smart-manage/node-a/config/` 添加配置目录。目录路径以 `/` 结尾；不要仅用 `spring.config.location` 指向外部目录，因为它会替换默认搜索位置，可能遗漏 JAR 内的公共与生产策略。更复杂的位置组合以 [Spring Boot 外部配置规则](https://docs.spring.io/spring-boot/reference/features/external-config.html)为准。

同机多实例各自使用独立目录与外部配置，选择同一 `prod` Profile；实例身份、端口、日志路径及共享设施要求见[支持的部署组合](../architecture/deployment.md#支持的部署组合)。

### 部署材料与必要配置

首次部署先按[生产密钥生成与部署](./production-keys.md)生成 SM2 密钥对和部署级 SM4 密钥。该指南包含 OpenAPI 凭据区别、配置接入、替换清单、备份及存量轮换边界。

采用通用配置激活和密钥文件导入时，节点 A 的部署目录如下。

```text
/opt/smart-manage/node-a/
├─ smart-manage-server.jar
├─ config/
│  ├─ application.yml
│  ├─ application-prod.yml
│  └─ deployment-keys.env
├─ logs/
└─ smfiles/
```

参考[生产配置模板](../../smart-manage-server/app/src/main/resources/application-prod.yml)，在 `config/application-prod.yml` 填写生产连接信息和实例配置。使用文件导入时，按[部署密钥文件](./production-keys.md#部署密钥文件)加载同目录的密钥文件并限制读取权限。外部配置文件保存在仓库外。

使用 systemd 托管时，将 `WorkingDirectory` 设为实例目录，`ExecStart` 使用 Java 可执行文件的绝对路径并保留所选方式的启动参数。应用启动时固定 JVM 为 `Asia/Shanghai`，pgJDBC 随 JVM 初始化连接会话时区。部署配置不得为应用连接覆盖 `TimeZone`，可在实际连接中用 `SHOW TimeZone` 核对。

备份与迁移时，将对应版本的 JAR 与整个 `config/` 成套保管，并记录对应的数据库和附件恢复点。完整恢复范围见[备份、恢复与发布回退](../architecture/deployment.md#备份恢复与发布回退)。

部署前逐项核对以下配置。清单中的变量名对应生产模板的占位符，已在外部 YAML 覆盖相应属性时无需重复设置环境变量。

- 数据库地址、用户名和密码；
- Redis 地址和密码；
- SM2 公私钥；
- SM4 敏感配置加密密钥；
- `SMART_MANAGE_CORS_ALLOWED_ORIGIN`；
- 首次安装确认 JAR 同级目录可写，按[管理员首次初始化](#管理员首次初始化)领取临时密码。
- `SMART_MANAGE_INSTANCE_ID`，且每个应用实例必须唯一。
- 可选 `SMART_MANAGE_HOST_ID`；显式配置时只能包含字母、数字、点、下划线和连字符。同一主机上的实例必须配置为相同值。
- `SMART_MANAGE_INTERNAL_BASE_URL`，且必须是其他应用实例可直接访问的 HTTPS 内部地址。
- `SMART_MANAGE_TRUSTED_PROXY_CIDRS`，且只能包含实际 Nginx 或负载均衡器网段。
- 应用监听端口、证书与信任配置按[应用 HTTPS 监听与代理核对](#应用-https-监听与代理核对)检查。

公共配置和生产配置均固定关闭 `sa-token.is-log`。Sa-Token 内置事件日志会输出完整会话 token，
因此 dev、test 和 prod 都不得重新开启；登录、退出和会话终止审计统一由项目受控的认证日志监听器记录。

连接池、端口、缓存和慢 SQL 等调优项及默认值以[生产配置模板](../../smart-manage-server/app/src/main/resources/application-prod.yml)为准，本文不重复维护默认值表。

敏感配置不得写入代码、文档、镜像、提交记录或日志。外部配置文件必须限制为仅服务运行账号和管理员可读，并纳入受控备份；环境变量或密钥管理设施仍可作为更高优先级的可选覆盖方式。

服务端敏感配置的密钥校验、密文格式与轮换边界遵守[服务端配置加密](../architecture/security.md#服务端配置加密)。不得直接替换密钥导致历史密文无法解密。

配置项以仓库内 `application.yml`、`application-*.yml` 和实际外部覆盖为准；配置入口、环境职责或必要部署条件变化时同步本文，不为每个默认值变化复制一份配置清单。

管理端点暴露与内建健康采样遵守[浏览器与生产边界](../architecture/security.md#浏览器与生产边界)，不能把进程内健康能力当成外部 HTTP 探针。

### 应用 HTTPS 监听与代理核对

生产模板默认监听 HTTP 8080。`SMART_MANAGE_INTERNAL_BASE_URL` 只声明本节点的内部访问地址，不会开启 TLS 或修改监听端口。[Nginx 示例](../../deploy/nginx/smart-manage.conf.example)通过 HTTPS 访问同机两个 JVM。以下是节点 A 的 `config/application-prod.yml` 网络配置片段，需合并到上述生产配置中。

```yaml
server:
  address: 127.0.0.1
  port: 8441
  ssl:
    enabled: true
    certificate: file:/etc/smart-manage/tls/node-a-fullchain.pem
    certificate-private-key: file:/etc/smart-manage/tls/node-a.key
smart-manage:
  infrastructure:
    trusted-proxy:
      cidrs: ["127.0.0.1/32"]
  system:
    runtime:
      instance-id: node-a
  domain:
    sys:
      monitor:
        cluster:
          internal-base-url: https://smart-manage-internal:8441/smart-manage-api
```

1. 同机部署时，让两个 JVM 都能将 `smart-manage-internal` 解析到 `127.0.0.1`。节点 B 使用独立实例 ID 和证书文件，监听及注册地址端口都改为 `8442`。跨主机时使用节点间可直达的内网地址，同步调整 upstream、代理网段和证书名称。
2. 两张证书的 DNS SAN 均需覆盖示例中的 `smart-manage-internal`，与 Nginx 的 `proxy_ssl_name` 和内部地址主机名匹配。保留 `proxy_ssl_verify on`，用 `proxy_ssl_trusted_certificate` 指向签发证书的内部 CA，并将该 CA 加入每个 JVM 使用的信任库。
3. 启动后分别核对两端 HTTPS 监听和证书链。按[反向代理和请求边界](../architecture/deployment.md#反向代理和请求边界)完成 `nginx -t` 和重载，再验证经代理的 API 请求以及两个节点间的双向定向诊断。

跨实例内部地址的限制与目标节点鉴权遵守[部署架构](../architecture/deployment.md#节点本地能力)。
