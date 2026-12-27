#Requires -Version 7.0

# 使用真实临时目录验证领域扫描，不运行 Maven 或连接数据库。
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$verifyScript = Join-Path $PSScriptRoot 'verify-domain-assembly.ps1'
$pwsh = Join-Path $PSHOME 'pwsh'
$temporaryDirectory = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
$testDirectory = Join-Path $temporaryDirectory ("smart_manage_domain_assembly_" + [guid]::NewGuid().ToString('N'))

function Write-FixtureFile {
    param([string]$RelativePath, [string]$Content)

    $filePath = Join-Path $fixtureRoot $RelativePath
    New-Item -ItemType Directory -Path (Split-Path -Parent $filePath) -Force | Out-Null
    Set-Content -LiteralPath $filePath -Value $Content -Encoding utf8NoBOM -NoNewline
}

function Add-FixtureDomain {
    param([string]$DomainName)

    Write-FixtureFile "smart-manage-server/domains/$DomainName/pom.xml" "<project><artifactId>smart-manage-domain-$DomainName</artifactId></project>"
    Write-FixtureFile "smart-manage-server/domains/$DomainName/src/main/resources/META-INF/smart-manage/migration.properties" "id=$DomainName"
    Write-FixtureFile "smart-manage-web/src/domain/$DomainName/applicationHomes.ts" 'export default [];'
}

$failures = @{
    'unexpected-module' = '后端领域目录与 Maven modules.*示例orders'
    'undeclared-domain' = '后端领域目录与 Maven modules.*inventory'
    'inactive-default' = 'current-domains.*activeByDefault'
    'platform-leak' = 'platform-only.*业务领域'
    'unconditional-leak' = 'current-domains.*之外'
    'wrong-artifact' = '领域 artifactId.*orders'
    'optional-dependency' = '传递运行时 JAR.*orders'
    'test-dependency' = '传递运行时 JAR.*orders'
    'wrong-type' = 'smart-manage-domains.*pom'
    'missing-platform-home' = 'applicationHomes.ts.*sys'
    'wrong-migration-case' = '领域迁移 id.*orders'
}
# 前后端和迁移声明都使用同一标识，确认即使目录与 POM 一致也会拒绝非法名称。
$invalidNames = @('all', 'common', 'sys', 'platform', 'target', 'sales-order', 'sales_order', 'Orders', '2orders')
foreach ($invalidName in $invalidNames) {
    $failures[$invalidName] = "业务领域标识无效: $invalidName"
}
$scenarios = @('platform-only', 'domain-only', 'build-output') + @($failures.Keys)
try {
    foreach ($scenario in $scenarios) {
        $fixtureRoot = Join-Path $testDirectory $scenario
        Write-FixtureFile 'smart-manage-server/pom.xml' '<project><modules><module>platform</module><module>domains</module><module>app</module></modules></project>'
        if ($scenario -ne 'missing-platform-home') {
            Write-FixtureFile 'smart-manage-web/src/domain/sys/applicationHomes.ts' 'export default [];'
        }
        $activation = '<activation><activeByDefault>true</activeByDefault></activation>'
        $domainName = if ($scenario -cin $invalidNames) { $scenario } elseif ($scenario -eq 'domain-only') { 'orders2' } else { 'orders' }
        $selection = "<modules><module>$domainName</module></modules><dependencies><dependency><groupId>top.chekfu</groupId><artifactId>smart-manage-domain-$domainName</artifactId></dependency></dependencies>"
        $isolated = ''
        $unconditional = ''
        $type = 'pom'
        if ($scenario -ne 'platform-only') {
            Add-FixtureDomain $domainName
        }
        switch ($scenario) {
            # 移除最后一个业务领域后，保留两个 profile，允许省略模块和依赖容器。
            'platform-only' { $selection = '' }
            # 无 BOM 的 UTF-8 配置也应完整显示中英文相邻的误填模块名。
            'unexpected-module' { $selection = $selection.Replace('<module>orders</module>', '<module>示例orders</module>') }
            'inactive-default' { $activation = '' }
            'platform-leak' { $isolated = $selection }
            'unconditional-leak' { $unconditional = $selection }
            'wrong-artifact' { Write-FixtureFile 'smart-manage-server/domains/orders/pom.xml' '<project><artifactId>smart-manage-domain-old</artifactId></project>' }
            'optional-dependency' { $selection = $selection.Replace('</dependency>', '<optional>true</optional></dependency>') }
            'test-dependency' { $selection = $selection.Replace('</dependency>', '<scope>test</scope></dependency>') }
            'wrong-type' { $type = 'jar' }
            'wrong-migration-case' { Write-FixtureFile 'smart-manage-server/domains/orders/src/main/resources/META-INF/smart-manage/migration.properties' 'id=Orders' }
        }
        Write-FixtureFile 'smart-manage-server/domains/pom.xml' @"
<project xmlns="http://maven.apache.org/POM/4.0.0">$unconditional<profiles>
<profile><id>current-domains</id>$activation$selection</profile>
<profile><id>platform-only</id>$isolated</profile>
</profiles></project>
"@
        Write-FixtureFile 'smart-manage-server/app/pom.xml' @"
<project><artifactId>smart-manage-app</artifactId><dependencies>
<dependency><groupId>top.chekfu</groupId><artifactId>smart-manage-platform</artifactId></dependency>
<dependency><groupId>top.chekfu</groupId><artifactId>smart-manage-domains</artifactId><type>$type</type></dependency>
</dependencies></project>
"@
        if ($scenario -ne 'domain-only') {
            # 聚合模块的格式检查会生成真实 target 目录，不能将它视为业务领域。
            Write-FixtureFile 'smart-manage-server/domains/target/checkstyle-result.xml' '<checkstyle/>'
            Write-FixtureFile 'smart-manage-server/domains/target/spotless-index' 'build-output'
        }
        if ($scenario -eq 'undeclared-domain') {
            # 完整但未声明的真实领域必须被拒绝，不能按是否存在 POM 等条件宽松过滤。
            Add-FixtureDomain 'inventory'
        }

        $verificationOutput = (& $pwsh -NoProfile -NonInteractive -File $verifyScript -RepositoryRoot $fixtureRoot 2>&1) -join "`n"
        $verificationExitCode = $LASTEXITCODE
        if ($failures.ContainsKey($scenario)) {
            if ($verificationExitCode -eq 0 -or $verificationOutput -notmatch $failures[$scenario]) {
                throw "${scenario}: 未按预期拒绝装配，实际输出：$verificationOutput"
            }
        } elseif ($verificationExitCode -ne 0) {
            throw "${scenario}: 有效领域装配未通过，实际输出：$verificationOutput"
        }
    }
} finally {
    if (Test-Path -LiteralPath $testDirectory) {
        # 只清理本测试创建的随机临时根目录，先核对解析后的绝对路径与归属。
        $resolvedTestDirectory = (Resolve-Path -LiteralPath $testDirectory).Path
        $temporaryPrefix = $temporaryDirectory.TrimEnd([char[]]@('\', '/')) + [System.IO.Path]::DirectorySeparatorChar
        if (-not $resolvedTestDirectory.StartsWith($temporaryPrefix, [System.StringComparison]::OrdinalIgnoreCase) -or
            [System.IO.Path]::GetFileName($resolvedTestDirectory) -notlike 'smart_manage_domain_assembly_*') {
            throw "拒绝清理测试范围外的目录：$resolvedTestDirectory"
        }
        Remove-Item -LiteralPath $resolvedTestDirectory -Recurse -Force
    }
}

Write-Host "Domain assembly real-directory verification: $($scenarios.Count) scenarios passed."
# 负例子进程会留下非零 LASTEXITCODE，成功时显式返回 0，避免 CI 的 pwsh 包装误判失败。
exit 0
