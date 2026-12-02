## 调用方接入指南

本文档包含当前服务端的认证协议、可执行调用示例和所选业务接口的参数与示例，可直接交付调用方。所有密钥都通过独立安全渠道交付，本文档不包含任何真实凭据。

### 接入准备

由平台管理员提供 HTTPS 服务地址、系统编码、已启用凭据的 Key ID、报文模式和 Base64 密钥，并确认应用已启用、已授权目标 API、代理用户和固定组织有效且调用 IP 符合策略。系统编码用于沟通识别；请求通过 Key ID 识别凭据。

调用 `/openapi/**` 无需浏览器登录、Cookie、Origin 或 CSRF Token。认证方式固定为 HMAC-SHA256；报文模式 `NONE`、`AES_256_GCM`、`SM4_GCM` 均需要签名。`NONE` 只使用 32 字节签名密钥；AES 使用彼此独立的 32 字节请求、响应密钥；SM4 使用彼此独立的 16 字节请求、响应密钥。密钥长度均指 Base64 解码后的字节数。

### 请求头与签名

| 请求头 | 规则 |
| --- | --- |
| `Content-Type` | 严格为 `application/json`，不要附加 charset |
| `X-Sm-Key-Id` | 管理员交付的 Key ID |
| `X-Sm-Timestamp` | 当前 Unix 秒时间戳，服务器允许前后 300 秒 |
| `X-Sm-Nonce` | 每次请求新生成的 8～100 位字母、数字或 `._-` 字符串 |
| `X-Sm-Request-Id` | 调用关联标识，字符和长度规则同 nonce，必须参与签名 |
| `Content-Digest` | `sha-256=:Base64(SHA-256(实际发送的原始请求体字节)):` |
| `Signature-Input` | 下方固定格式，组件、参数和顺序不能改变 |
| `Signature` | `sm1=:Base64(HMAC-SHA256(签名基串)):` |

固定 `Signature-Input`：

```text
sm1=("@method" "@path" "@query" "content-type" "content-digest" "x-sm-key-id" "x-sm-timestamp" "x-sm-nonce" "x-sm-request-id");created={timestamp};keyid="{keyId}";nonce="{nonce}";alg="hmac-sha256"
```

按 RFC 9421 固定组件格式构造如下 UTF-8 签名基串。行之间仅使用 LF，最后一行没有换行；方法保持实际 HTTP 方法的大写形式。本项目 `path` 使用业务接口目录发布的 `/openapi/...` 路径，不包含域名、部署 context path 和查询串。例如完整 URL 是 `https://api.example.com/smart-manage-api/openapi/sys/base/basic-data/v1/items/query`，签名 path 仍为 `/openapi/sys/base/basic-data/v1/items/query`。`query` 是带前导 `?` 的原始查询串，无查询串时固定为 `?`。禁止解码、排序或重新编码查询串。

```text
"@method": {method}
"@path": {path}
"@query": {query}
"content-type": application/json
"content-digest": {Content-Digest}
"x-sm-key-id": {keyId}
"x-sm-timestamp": {timestamp}
"x-sm-nonce": {nonce}
"x-sm-request-id": {requestId}
"@signature-params": {Signature-Input 去掉 sm1= 前缀}
```

先序列化业务 JSON；加密模式再加密并序列化信封；最后计算实际发送字节的摘要与签名。签名后不能再格式化 JSON。nonce 在 Redis 中保留 10 分钟，同一凭据下只能消费一次；重试使用新的时间戳、nonce 和签名。Request ID 是排查关联标识，不提供业务幂等保证，写入接口重试前应先确认业务结果。

### 报文加密与响应解析

`NONE` 直接发送业务 JSON，响应直接为完整 `Result`。另外两种模式的请求体为以下信封，`algorithm` 分别为 `AES-256-GCM` 或 `SM4-GCM`：

```json
{"version":"1","algorithm":"AES-256-GCM","keyId":"由管理员交付","iv":"Base64(12字节随机IV)","ciphertext":"Base64(不含认证标签的密文)","tag":"Base64(16字节认证标签)"}
```

GCM 使用每次新生成的 12 字节随机 IV、128 位认证标签。AAD 为以下文本的 UTF-8 字节，字段顺序固定、行之间为 LF、末尾没有换行。响应解密复用原请求的 method、path、query、created、nonce、requestId，只将 direction 改为 response。

```text
version=1
algorithm={AES-256-GCM 或 SM4-GCM}
keyId={keyId}
direction={request 或 response}
method={method}
path={path}
query={query}
created={timestamp}
nonce={nonce}
requestId={requestId}
```

响应的 `Result` 字段包括 `code`、`msg`、`data`、`traceId` 和 `feedbackLevel`。`code=0` 表示成功，非零表示失败；HTTP 200 本身不能判断业务成功。

加密模式首先检查外层 Result：外层 `code=0` 时，`data` 为响应信封，使用响应密钥和 response AAD 解密，得到完整的内层 Result，再判断内层 `code`。下文业务接口的返回参数和结构示例描述内层 Result 的业务 `data`；完整结果形如 `{"code":0,"msg":"","data":{业务数据},"traceId":"诊断标识","feedbackLevel":null}`。普通协议、认证或访问拒绝可能返回未加密失败 Result，不能将其当作信封解析。收到加密信封时还须核对 version、algorithm、keyId；标签验证失败必须拒绝使用响应。

### 常见失败排查

| 现象 | 优先检查 |
| --- | --- |
| 认证失败 | Key ID、启用/过期状态、Base64 密钥、系统时间、IP 策略、实际发送字节和固定签名格式 |
| 重放拒绝 | 是否重复使用同一 Key ID 的 nonce；每次重试重新签名 |
| 无权访问 | 应用授权、API 发布状态、代理用户及固定组织是否有效 |
| 报文认证失败 | 密钥方向、算法、IV/标签长度，以及 AAD 各字段与原请求是否一致 |
| 业务失败 | 解析完整 Result，并按对应接口参数说明核对请求 |

向平台排查时提供调用时间、Key ID、Request ID、Result 中的 traceId 和错误码。不要在日志、工单或此文档中填写密钥、签名材料或含敏感字段的原始数据。

平台调用监控会为通过认证、授权及报文解密的业务调用保留经过脱敏和限长的请求/响应诊断副本，并按部署的日志保留配置清理；认证失败请求不保存正文。诊断副本可能因脱敏、截断或历史记录而缺少内容，排查时仍应提供 Request ID、traceId 和发生时间。

### 运行 Java 示例

示例使用 JDK 21、Jackson 3 和 Bouncy Castle，与服务端实际算法实现一致，支持三种报文模式。将下方代码保存为 `src/main/java/OpenApiClient.java`，在该独立工程根目录创建以下 `pom.xml`：

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>example</groupId>
  <artifactId>smart-manage-openapi-client</artifactId>
  <version>1.0.0</version>
  <properties>
    <maven.compiler.release>21</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <dependencies>
    <dependency>
      <groupId>tools.jackson.core</groupId>
      <artifactId>jackson-databind</artifactId>
      <version>3.1.5</version>
    </dependency>
    <dependency>
      <groupId>org.bouncycastle</groupId>
      <artifactId>bcprov-jdk18on</artifactId>
      <version>1.84</version>
    </dependency>
  </dependencies>
  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-compiler-plugin</artifactId>
        <version>3.15.0</version>
      </plugin>
    </plugins>
  </build>
</project>
```

通过环境变量提供 `SM_OPENAPI_URL`（所选 API 的完整 HTTPS URL）、`SM_OPENAPI_PATH`（下方接口目录中的 `/openapi/...` 路径，用于签名和 AAD）、`SM_OPENAPI_KEY_ID`、`SM_OPENAPI_SIGNING_KEY`、`SM_OPENAPI_MODE`（NONE、AES_256_GCM 或 SM4_GCM）；加密模式额外提供 `SM_OPENAPI_REQUEST_KEY`、`SM_OPENAPI_RESPONSE_KEY`。所有密钥变量均为 Base64。业务请求 JSON 保存到 UTF-8 文件 `request.json`；不要把凭据写入源码或提交到版本库。

在工程根目录编译并复制依赖：

```shell
mvn package dependency:copy-dependencies
```

Windows 运行：

```shell
java -cp "target/classes;target/dependency/*" OpenApiClient request.json
```

Linux/macOS 运行：

```shell
java -cp "target/classes:target/dependency/*" OpenApiClient request.json
```

示例不会自动重试，并校验 HTTP 状态、外层响应、信封和内层业务结果；成功时只输出成功提示和 Request ID，不把业务正文写入终端日志。首次接入按下方所选接口的“请求结构示例”准备 request.json。
