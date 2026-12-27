#Requires -Version 7.0

# 在构建完成后检查实际产物，防止矩阵参数丢失时两组作业执行相同内容。
[CmdletBinding()]
param(
    [Parameter(Mandatory, ParameterSetName = 'Backend')][switch]$Redis,
    [Parameter(Mandatory, ParameterSetName = 'Web')][ValidateSet('current', 'platform-only')][string]$Frontend
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$root = Split-Path -Parent $PSScriptRoot

if ($Redis) {
    # 缺少端口时 JUnit 会将整类测试标记为跳过，Maven 仍可能成功。
    $platform = Join-Path $root 'smart-manage-server/platform'
    $sources = Join-Path $platform 'src/test/java'
    $suites = @(Get-ChildItem -LiteralPath $sources -Recurse -File -Filter '*RedisTests.java')
    if (!$suites.Count) { throw '找不到 Redis 集成测试' }
    foreach ($suite in $suites) {
        $relativePath = [IO.Path]::GetRelativePath($sources, $suite.FullName)
        $className = $relativePath -creplace '\.java$', '' -replace '[/\\]', '.'
        $report = Join-Path $platform "target/surefire-reports/TEST-$className.xml"
        [xml]$result = Get-Content -LiteralPath $report -Encoding utf8 -Raw
        $summary = $result.testsuite
        if ($summary.name -cne $className -or [int]$summary.tests -lt 1 -or [int]$summary.skipped -ne 0 -or
            [int]$summary.errors -ne 0 -or [int]$summary.failures -ne 0) {
            throw "Redis 集成测试未完整通过：$className"
        }
    }
    Write-Host "Redis 集成测试报告核对通过，共 $($suites.Count) 个测试类。"
    return
}

$web = Join-Path $root 'smart-manage-web'
$report = Get-Content -LiteralPath (Join-Path $web 'dist/.vite/build-report.json') -Encoding utf8 -Raw | ConvertFrom-Json
$generated = @('public/js/sm2.js', 'src/domain/common/component/iconCatalog.generated.json')
if ($Frontend -eq 'platform-only') {
    $expected = @('sys')
} else {
    $expected = @(Get-ChildItem -LiteralPath (Join-Path $web 'src/domain') -Directory |
        Where-Object { $_.Name -cne 'common' } | ForEach-Object Name)
    # 仅平台构建会有意重写这两份注册表，仓库只保存默认装配版本。
    $generated += @('src/domain/common/registry/registry.gen.ts', 'src/domain/common/registry/applicationHomes.gen.ts')
}
if ('sys' -cnotin $expected -or (Compare-Object -CaseSensitive $expected @($report.domains))) {
    throw "前端构建领域不一致，期望 [$($expected -join ',')]，实际 [$($report.domains -join ',')]"
}

# 仅用 git diff 会漏掉生成器重建的未跟踪文件。
git -C $web ls-files --error-unmatch -- @generated | Out-Null
if ($LASTEXITCODE -ne 0) { throw '前端生成文件未全部纳入版本管理' }
git -C $web diff --exit-code --stat HEAD -- @generated
if ($LASTEXITCODE -ne 0) { throw '前端生成文件与已提交内容不一致' }
Write-Host "前端 $Frontend 构建领域与生成文件核对通过。"
