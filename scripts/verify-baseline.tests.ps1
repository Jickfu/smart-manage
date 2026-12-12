# 使用当前进程函数替身验证危险清理路径，不连接任何真实数据库。
$ErrorActionPreference = 'Stop'
$createdNames = [System.Collections.Generic.HashSet[string]]::new()
$verifyScript = Join-Path $PSScriptRoot 'verify-baseline.ps1'

function Get-Command {
    param($Name, $CommandType, $ErrorAction)
    [pscustomobject]@{ Source = 'Invoke-TestPsql' }
}
function Invoke-TestPsql {
    $global:LASTEXITCODE = 0
    $commandText = $args -join ' '
    if ($commandText -eq '--version') { return 'psql (PostgreSQL) 16.0' }
    if ($commandText -match 'CREATE DATABASE (\w+)') {
        $testState.createCount++
        if (!$createdNames.Add($Matches[1])) { throw '验证库名称重复' }
        if ($Matches[1] -notmatch '^smart_manage_verify_[a-f0-9]{32}$') { throw '验证库名不是随机 UUID' }
        if ($testState.scenario -eq 'create-failure') { $global:LASTEXITCODE = 31 }
    } elseif ($commandText -match 'DROP DATABASE') {
        $testState.dropCount++
        if ($testState.scenario -in @('double-failure', 'cleanup-failure')) { $global:LASTEXITCODE = 43 }
    } elseif ($commandText -match 'SELECT count\(\*\) FROM t_sys_menu') { return '0' }
    else { return 'test-catalog-entry' }
}
function Invoke-TestMaven {
    if ($testState.scenario -eq 'platform-only' -and $args -contains 'test' -and
        $args -notcontains '-Pplatform-only') {
        throw '平台隔离模式未传入真实 PostgreSQL 测试'
    }
    if ($testState.scenario -ne 'platform-only' -and $args -contains '-Pplatform-only') {
        throw '默认装配不应启用平台隔离 profile'
    }
    $global:LASTEXITCODE = if ($testState.scenario -in @('migration-failure', 'double-failure')) { 37 }
    elseif ($testState.scenario -eq 'test-failure' -and $args -contains 'test') { 39 }
    else { 0 }
}
function Get-Content {
    param($LiteralPath, [switch]$Raw)
    if ($LiteralPath -notmatch 'domains[\\/]pom.xml$') { throw "非预期配置读取：$LiteralPath" }
    # 用两个其他业务领域验证通用装配，不让测试依赖上游当前的 Demo 清单。
    return '<project><profiles><profile><id>current-domains</id><modules><module>orders</module><module>invoices</module></modules></profile><profile><id>platform-only</id></profile></profiles></project>'
}
function Invoke-TestNode {
    $expectedFrontend = if ($testState.scenario -eq 'platform-only') { 'sys' } else { 'all' }
    $expectedBackend = if ($testState.scenario -eq 'platform-only') { 'sys' } else { 'sys,orders,invoices' }
    if ($env:SMART_MANAGE_DOMAINS -ne $expectedFrontend -or $args -notcontains "--backend-domains=$expectedBackend") {
        throw '权限校验的前后端选择不正确'
    }
    $global:LASTEXITCODE = 0
}

foreach ($scenario in @('create-failure', 'migration-failure', 'double-failure', 'cleanup-failure', 'success', 'test-failure', 'current-domains', 'platform-only')) {
    $testState = @{ createCount = 0; dropCount = 0; scenario = $scenario }

    $failure = $null
    try {
        $businessArguments = @{}
        if ($scenario -eq 'platform-only') {
            $businessArguments = @{ PlatformOnly = $true }
        }
        & $verifyScript -PsqlPath 'test-psql' -MavenPath 'Invoke-TestMaven' -NodePath 'Invoke-TestNode' -DbPassword 'unused' @businessArguments
    } catch { $failure = $_.Exception.Message }
    if ($testState.createCount -ne 1) { throw "${scenario}: 未执行预期建库" }
    $expectedDrops = if ($scenario -eq 'create-failure') { 0 } else { 1 }
    if ($testState.dropCount -ne $expectedDrops) { throw "${scenario}: 清理次数不符合建库所有权" }
    $expectedError = switch ($scenario) {
        'create-failure' { 'exit code 31' }
        'migration-failure' { 'Flyway failed with exit code 37' }
        'test-failure' { 'PostgreSQL integration tests failed with exit code 39' }
        'double-failure' { 'exit code 37' }
        'cleanup-failure' { 'exit code 43' }
        default { $null }
    }
    if (($null -eq $expectedError -and $null -ne $failure) -or
        ($null -ne $expectedError -and $failure -notlike "*$expectedError*")) {
        throw "${scenario}: 原始失败未保留，实际 $failure"
    }
}
Write-Host 'Baseline cleanup safety and domain assembly arguments: 8 scenarios passed.'
