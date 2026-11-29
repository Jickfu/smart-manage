# Maven 根目录标记

Maven 3 从入口 POM 向上查找 `.mvn`，以此确定 `maven.multiModuleProjectDirectory`。保留本目录，使父 POM 的 Java 格式配置在仓库根目录、后端目录及子模块目录执行时均指向同一位置。

格式与验证要求见[质量验证](../../docs/development/verification.md#java-格式化与-ide-对齐)。
