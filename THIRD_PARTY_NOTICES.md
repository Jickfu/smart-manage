# 第三方软件说明

Smart Manage 使用以下第三方开源软件。依赖自身的许可证继续适用于对应第三方代码。

| 软件 | 用途 | 版本 | 许可证 | 项目地址 |
| --- | --- | --- | --- | --- |
| Authlete HTTP Message Signatures | RFC 9421 Structured Fields 解析与签名基串构造 | 1.8 | Apache License 2.0 | https://github.com/authlete/http-message-signatures |
| IPAddress | IPv4/IPv6 字面量、CIDR 与子网包含判断 | 5.6.2 | Apache License 2.0 | https://github.com/seancfoley/IPAddress |
| commonmark-java（含 GFM Tables 扩展） | API 接口文档的 CommonMark AST、表格构造与渲染 | 0.29.0 | BSD 2-Clause | https://github.com/commonmark/commonmark-java |
| jsoup | 邮件 HTML 正文解析与校验 | 1.23.2 | MIT | https://jsoup.org/ |
| VitePress | 独立设计文档浏览、静态构建及本地检索 | 1.6.4 | MIT | https://github.com/vuejs/vitepress |
| Vue | 独立文档工具渲染，不进入 React 管理端 | 3.5.24 | MIT | https://github.com/vuejs/core |
| Apache ECharts | 桌面管理端图表和独立文档工具的图表示例 | 6.1.0 | Apache License 2.0 | https://github.com/apache/echarts |

后端依赖由 Maven 根据[父 POM](./smart-manage-server/pom.xml) 和各模块 POM 解析。[桌面管理端](./smart-manage-web/pnpm-lock.yaml)和[独立文档工具](./tools/design-docs/pnpm-lock.yaml)分别维护各自的 pnpm 锁定文件。
