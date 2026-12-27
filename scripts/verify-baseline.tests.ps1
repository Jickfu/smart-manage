#Requires -Version 7.0

# 使用当前进程函数替身验证危险清理路径，不连接任何真实数据库。
$ErrorActionPreference = 'Stop'
$createdNames = [System.Collections.Generic.HashSet[string]]::new()
$verifyScript = Join-Path $PSScriptRoot 'verify-baseline.ps1'
$originalPassword = $env:PGPASSWORD
$originalDomains = $env:SMART_MANAGE_DOMAINS
$originalEncoding = $env:PGCLIENTENCODING

# 从父 POM 核对两个插件的凭据来源，禁止将真实凭据展开到调试输出和测试报告。
[xml]$parentPom = Get-Content -Encoding utf8 -LiteralPath (Join-Path $PSScriptRoot '../smart-manage-server/pom.xml') -Raw
$profile = @($parentPom.project.profiles.profile | Where-Object { $_.id -eq 'baseline-postgres' })
if ($profile.Count -ne 1 -or $null -ne $profile[0].activation) { throw '空库配置必须显式启用' }
$plugins = $profile[0].build.plugins.plugin
$flyway = ($plugins | Where-Object { $_.artifactId -eq 'flyway-maven-plugin' }).configuration
$surefire = ($plugins | Where-Object { $_.artifactId -eq 'maven-surefire-plugin' }).configuration
if ($flyway.password -cne '${env.PGPASSWORD}' -or
    $surefire.systemPropertyVariables.'smartManage.testDbPassword' -cne '${env.PGPASSWORD}' -or
    $surefire.enablePropertiesElement -cne 'false') { throw '空库验证凭据映射或测试报告配置不正确' }

function Get-Command {
    param($Name, $CommandType, $ErrorAction)
    [pscustomobject]@{ Source = 'Invoke-TestPsql' }
}
function Invoke-TestPsql {
    $global:LASTEXITCODE = 0
    $commandText = $args -join ' '
    if ($commandText -eq '--version') { return 'psql (PostgreSQL) 16.0' }
    if ($env:PGPASSWORD -cne $testState.credential -or $args -notcontains '-X' -or $args -notcontains '-w') {
        throw 'psql 未使用本次凭据或未关闭启动配置与交互提示'
    }
    if ($commandText -match 'CREATE DATABASE (\w+)') {
        $testState.createCount++
        $testState.database = $Matches[1]
        if (!$createdNames.Add($Matches[1])) { throw '验证库名称重复' }
        if ($Matches[1] -notmatch '^smart_manage_verify_[a-f0-9]{32}$') { throw '验证库名不是随机 UUID' }
        if ($testState.scenario -eq 'create-failure') { $global:LASTEXITCODE = 31 }
    } elseif ($commandText -match 'DROP DATABASE') {
        $testState.dropCount++
        if ($commandText -notlike "*DROP DATABASE $($testState.database) WITH (FORCE)*") { throw '清理目标不是本次创建的库' }
        if ($testState.scenario -in @('double-failure', 'cleanup-failure')) { $global:LASTEXITCODE = 43 }
    } elseif ($commandText -match 'SELECT count\(\*\) FROM t_sys_menu menu') {
        if ($testState.scenario -eq 'missing-result') { return }
        return '0'
    } elseif ($testState.scenario -eq 'catalog-failure' -and $commandText -match 'SELECT number FROM t_sys_permission') {
        $global:LASTEXITCODE = 45
    }
    else { return 'test-catalog-entry' }
}
function Invoke-TestMaven {
    $expectedProfile = if ($testState.scenario -eq 'platform-only' -and $args -contains 'test') {
        '-Pbaseline-postgres,platform-only'
    } else { '-Pbaseline-postgres' }
    if ($args -notcontains $expectedProfile) { throw 'Maven 空库配置或领域装配选择不正确' }
    if ($env:PGPASSWORD -cne $testState.credential -or ($args -join ' ') -match 'password=' -or
        ($args -join ' ').Contains($testState.credential)) { throw 'Maven 凭据传递方式不正确' }
    $global:LASTEXITCODE = if ($testState.scenario -in @('migration-failure', 'double-failure')) { 37 }
    elseif ($testState.scenario -eq 'test-failure' -and $args -contains 'test') { 39 }
    else { 0 }
}
function Get-Content {
    param($LiteralPath, [switch]$Raw, [string]$Encoding)
    if (!$Raw -or $Encoding -ne 'utf8') { throw '领域装配声明需要按 UTF-8 读取完整内容' }
    if ($LiteralPath -notmatch 'domains[\\/]pom.xml$') { throw "非预期配置读取：$LiteralPath" }
    if ($testState.scenario -eq 'empty-modules') {
        return '<project xmlns="http://maven.apache.org/POM/4.0.0"><profiles><profile><id>current-domains</id><modules/></profile></profiles></project>'
    }
    if ($testState.scenario -eq 'no-modules') {
        return '<project><profiles><profile><id>current-domains</id></profile></profiles></project>'
    }
    # 用两个其他业务领域验证通用装配，不让测试依赖上游当前的 Demo 清单。
    return '<project><profiles><profile><id>current-domains</id><modules><module>orders</module><module>invoices</module></modules></profile><profile><id>platform-only</id></profile></profiles></project>'
}
function Invoke-TestNode {
    if ($env:PGPASSWORD) { throw '权限目录校验不应获得数据库凭据' }
    $testState.catalogs = @($args | Where-Object { $_ -match '^--.+-file=' } | ForEach-Object { ($_ -split '=', 2)[1] })
    if ($testState.catalogs.Count -ne 4) { throw '临时目录文件数量不正确' }
    $expectedFrontend = if ($testState.scenario -eq 'platform-only') { 'sys' } else { 'all' }
    $expectedBackend = if ($testState.scenario -in @('platform-only', 'empty-modules', 'no-modules')) { 'sys' } else { 'sys,orders,invoices' }
    if ($env:SMART_MANAGE_DOMAINS -ne $expectedFrontend -or $args -notcontains "--backend-domains=$expectedBackend") {
        throw '权限校验的前后端选择不正确'
    }
    $global:LASTEXITCODE = if ($testState.scenario -eq 'node-failure') { 47 } else { 0 }
}

# 最后保留一个预期失败的子命令，避免 CI 对执行结果的判断依赖最后一项成功。
$scenarios = @('missing-credential', 'create-failure', 'migration-failure', 'double-failure',
    'test-failure', 'missing-result', 'catalog-failure', 'node-failure',
    'empty-modules', 'no-modules', 'current-domains', 'platform-only', 'cleanup-failure')
foreach ($scenario in $scenarios) {
    $testState = @{ createCount = 0; dropCount = 0; scenario = $scenario; credential = [Guid]::NewGuid().ToString('N') }

    $failure = $null
    try {
        $businessArguments = @{}
        $inherited = $testState.credential
        if ($scenario -eq 'missing-credential') { $inherited = $null }
        if ($scenario -eq 'platform-only') {
            $inherited = [Guid]::NewGuid().ToString('N')
            $businessArguments = @{ PlatformOnly = $true; DbPassword = $testState.credential }
        }
        $env:PGPASSWORD = $inherited
        & $verifyScript -PsqlPath 'test-psql' -MavenPath 'Invoke-TestMaven' -NodePath 'Invoke-TestNode' @businessArguments
    } catch { $failure = $_.Exception.Message }
    finally {
        $restored = $env:PGPASSWORD -ceq $inherited -and $env:SMART_MANAGE_DOMAINS -ceq $originalDomains -and $env:PGCLIENTENCODING -ceq $originalEncoding
        $env:PGPASSWORD = $originalPassword
        $env:SMART_MANAGE_DOMAINS = $originalDomains
        $env:PGCLIENTENCODING = $originalEncoding
    }
    if (!$restored) { throw "${scenario}: 未恢复进程环境" }
    foreach ($catalog in $testState.catalogs) {
        if (Test-Path -LiteralPath $catalog) { throw "${scenario}: 临时目录文件未清理" }
    }
    $expectedCreates = if ($scenario -eq 'missing-credential') { 0 } else { 1 }
    if ($testState.createCount -ne $expectedCreates) { throw "${scenario}: 未执行预期建库" }
    $expectedDrops = if ($scenario -in @('missing-credential', 'create-failure')) { 0 } else { 1 }
    if ($testState.dropCount -ne $expectedDrops) { throw "${scenario}: 清理次数不符合建库所有权" }
    $expectedError = switch ($scenario) {
        'missing-credential' { 'PGPASSWORD' }
        'missing-result' { 'menu feature consistency verification failed' }
        'catalog-failure' { 'permission catalog query failed with exit code 45' }
        'node-failure' { 'permission catalog verification failed with exit code 47' }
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
Write-Host "Baseline cleanup safety and domain assembly arguments: $($scenarios.Count) scenarios passed."
# 只有全部断言通过才返回成功，防止 GitHub Actions 将替身留下的非零退出码当作脚本失败。
exit 0
