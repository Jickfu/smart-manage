# 使用真实临时目录验证领域扫描，不运行 Maven 或连接数据库。
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$verifyScript = Join-Path $PSScriptRoot 'verify-domain-assembly.ps1'
$powershellExecutable = (Get-Process -Id $PID).Path
$temporaryDirectory = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
$testDirectory = Join-Path $temporaryDirectory ("smart_manage_domain_assembly_" + [guid]::NewGuid().ToString('N'))
$utf8Encoding = New-Object System.Text.UTF8Encoding($false)

function Write-FixtureFile {
    param([string]$RelativePath, [string]$Content)

    $filePath = Join-Path $fixtureRoot $RelativePath
    New-Item -ItemType Directory -Path (Split-Path -Parent $filePath) -Force | Out-Null
    [System.IO.File]::WriteAllText($filePath, $Content, $utf8Encoding)
}

function Add-FixtureDomain {
    param([string]$DomainName)

    Write-FixtureFile "smart-manage-server/domains/$DomainName/pom.xml" '<project/>'
    Write-FixtureFile "smart-manage-server/domains/$DomainName/src/main/resources/META-INF/smart-manage/migration.properties" "id=$DomainName"
    Write-FixtureFile "smart-manage-web/src/domain/$DomainName/applicationHomes.ts" 'export default [];'
}

try {
    foreach ($scenario in @('platform-only', 'domain-only', 'build-output', 'undeclared-domain')) {
        $fixtureRoot = Join-Path $testDirectory $scenario
        Write-FixtureFile 'smart-manage-server/pom.xml' '<project><modules><module>platform</module><module>domains</module><module>app</module></modules></project>'
        if ($scenario -eq 'platform-only') {
            # 移除最后一个业务领域后，保留两个 profile，允许省略模块和依赖容器。
            Write-FixtureFile 'smart-manage-server/domains/pom.xml' '<project xmlns="http://maven.apache.org/POM/4.0.0"><profiles><profile><id>current-domains</id></profile><profile><id>platform-only</id></profile></profiles></project>'
            Write-FixtureFile 'smart-manage-web/src/domain/sys/applicationHomes.ts' 'export default [];'
        } else {
            Write-FixtureFile 'smart-manage-server/domains/pom.xml' @'
<project><profiles>
<profile><id>current-domains</id><modules><module>orders</module></modules><dependencies><dependency><groupId>top.chekfu</groupId><artifactId>smart-manage-domain-orders</artifactId></dependency></dependencies></profile>
<profile><id>platform-only</id></profile>
</profiles></project>
'@
            Add-FixtureDomain 'orders'
        }
        Write-FixtureFile 'smart-manage-server/app/pom.xml' '<project><artifactId>smart-manage-app</artifactId><dependencies><dependency><artifactId>smart-manage-domains</artifactId></dependency></dependencies></project>'
        if ($scenario -ne 'domain-only') {
            # 聚合模块的格式检查会生成真实 target 目录，不能将它视为业务领域。
            Write-FixtureFile 'smart-manage-server/domains/target/checkstyle-result.xml' '<checkstyle/>'
            Write-FixtureFile 'smart-manage-server/domains/target/spotless-index' 'build-output'
        }
        if ($scenario -eq 'undeclared-domain') {
            # 完整但未声明的真实领域必须被拒绝，不能按是否存在 POM 等条件宽松过滤。
            Add-FixtureDomain 'inventory'
        }

        $verificationOutput = (& $powershellExecutable -NoProfile -ExecutionPolicy Bypass -File $verifyScript -RepositoryRoot $fixtureRoot 2>&1) -join "`n"
        $verificationExitCode = $LASTEXITCODE
        if ($scenario -eq 'undeclared-domain') {
            if ($verificationExitCode -eq 0 -or $verificationOutput -notmatch '后端领域目录与 Maven modules' -or
                $verificationOutput -notmatch 'inventory') {
                throw "${scenario}: 未拒绝未声明的真实领域，实际输出：$verificationOutput"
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

Write-Host 'Domain assembly real-directory verification: 4 scenarios passed.'
# 负例子进程会留下非零 LASTEXITCODE，成功时显式返回 0，避免 CI 的 pwsh 包装误判失败。
exit 0
