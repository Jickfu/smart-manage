#Requires -Version 7.0

<#
.SYNOPSIS
校验后端领域聚合、前端领域目录和迁移身份一致，业务领域标识须为小写字母开头的小写字母与数字组合。
all、common、sys、platform 和 target 为保留名。忽略 Maven 的 target 构建输出，但拒绝将其声明为业务领域。
#>
[CmdletBinding()]
param(
    [string]$RepositoryRoot
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($RepositoryRoot)) {
    $scriptDirectory = Split-Path -Parent $MyInvocation.MyCommand.Path
    $RepositoryRoot = Split-Path -Parent $scriptDirectory
}
$resolvedRoot = (Resolve-Path -LiteralPath $RepositoryRoot).Path
$backendDomainsRoot = Join-Path $resolvedRoot 'smart-manage-server/domains'
$frontendDomainsRoot = Join-Path $resolvedRoot 'smart-manage-web/src/domain'
$violations = [System.Collections.Generic.List[string]]::new()

function Add-Violation([string]$Message) {
    $violations.Add($Message)
}

function Assert-SameValues([string]$Label, [string[]]$Expected, [string[]]$Actual) {
    $difference = @(Compare-Object -CaseSensitive -ReferenceObject @($Expected | Sort-Object) -DifferenceObject @($Actual | Sort-Object))
    if ($difference.Count -gt 0) {
        Add-Violation "$Label 不一致；期望 [$($Expected -join ',')]，实际 [$($Actual -join ',')]"
    }
}

function Get-PomValue([System.Xml.XmlElement]$Element, [string]$Field) {
    $child = $Element.SelectSingleNode("*[local-name()='$Field']")
    if ($null -eq $child) { return '' }
    return $child.InnerText.Trim()
}

[xml]$aggregatorPom = Get-Content -Encoding utf8 -LiteralPath (Join-Path $backendDomainsRoot 'pom.xml') -Raw
$currentProfiles = @($aggregatorPom.project.profiles.profile | Where-Object { $_.id -ceq 'current-domains' })
$platformOnlyProfiles = @($aggregatorPom.project.profiles.profile | Where-Object { $_.id -ceq 'platform-only' })
if ($currentProfiles.Count -ne 1) { Add-Violation 'domains/pom.xml 必须声明唯一 current-domains profile' }
if ($platformOnlyProfiles.Count -ne 1) { Add-Violation 'domains/pom.xml 必须声明唯一 platform-only profile' }

# 模块决定 reactor 编译范围，依赖决定 app 随包交付范围。隔离装配必须同时排除两者。
$domainDependencies = "*[local-name()='dependencies']/*[local-name()='dependency'][starts-with(normalize-space(*[local-name()='artifactId']), 'smart-manage-domain-')]"
$domainEntries = "*[local-name()='modules']/*[local-name()='module'] | $domainDependencies"
if ($aggregatorPom.project.SelectNodes($domainEntries).Count -gt 0) {
    Add-Violation '聚合模块不得在 current-domains 之外无条件声明业务领域'
}
if ($platformOnlyProfiles.Count -eq 1 -and $platformOnlyProfiles[0].SelectNodes($domainEntries).Count -gt 0) {
    Add-Violation 'platform-only 不得装配业务领域模块或依赖'
}

# 聚合模块的格式检查也会创建 target；只排除构建目录，真实领域仍必须完整声明。
$backendDomainNames = @(Get-ChildItem -LiteralPath $backendDomainsRoot -Directory |
    Where-Object { $_.Name -cne 'target' } |
    ForEach-Object { $_.Name } | Sort-Object)
if ($currentProfiles.Count -eq 1) {
    $profile = $currentProfiles[0]
    $activation = $profile.SelectSingleNode("*[local-name()='activation']")
    if ($null -eq $activation -or (Get-PomValue $activation 'activeByDefault') -ne 'true') {
        Add-Violation 'current-domains 必须通过 activeByDefault 默认启用'
    }
    # 纯平台可省略两个容器。按节点取集合，兼容 Maven 默认命名空间和无命名空间的测试 POM。
    $modules = @($profile.SelectNodes("*[local-name()='modules']/*[local-name()='module']") |
        ForEach-Object { $_.InnerText.Trim() })
    # 同一标识用于 Java 包、迁移目录和前端领域选择。检查 POM 声明，避免扫描时忽略的 target 被用作领域。
    $reservedNames = @('all', 'common', 'sys', 'platform', 'target')
    foreach ($moduleName in $modules) {
        if ($moduleName -cnotmatch '^[a-z][a-z0-9]*$' -or $moduleName -cin $reservedNames) {
            Add-Violation "业务领域标识无效: $moduleName。须以小写字母开头，仅含小写字母和数字，且不能使用 $($reservedNames -join '、')"
        }
    }
    $dependencyNames = @(foreach ($dependency in $profile.SelectNodes($domainDependencies)) {
        $artifactId = Get-PomValue $dependency 'artifactId'
        # optional 或非运行期依赖仍会在 reactor 中成功编译，却不会随聚合 POM 传递给 app。
        if ((Get-PomValue $dependency 'optional') -eq 'true' -or
            (Get-PomValue $dependency 'scope') -cnotin @('', 'compile', 'runtime') -or
            (Get-PomValue $dependency 'type') -cnotin @('', 'jar')) {
            Add-Violation "聚合依赖必须传递运行时 JAR: $artifactId"
        }
        "$(Get-PomValue $dependency 'groupId'):$artifactId"
    })
    $expectedNames = @($backendDomainNames | ForEach-Object { "top.chekfu:smart-manage-domain-$_" })
    Assert-SameValues '后端领域目录与 Maven modules' $backendDomainNames $modules
    Assert-SameValues '后端领域目录与聚合依赖' $expectedNames $dependencyNames
}

if (-not (Test-Path -LiteralPath (Join-Path $frontendDomainsRoot 'sys/applicationHomes.ts') -PathType Leaf)) {
    Add-Violation '前端领域缺少 applicationHomes.ts: sys'
}
$frontendDomainNames = @(Get-ChildItem -LiteralPath $frontendDomainsRoot -Directory |
    Where-Object { $_.Name -cnotin @('sys', 'common') } |
    ForEach-Object { $_.Name } | Sort-Object)
Assert-SameValues '前后端业务领域' $backendDomainNames $frontendDomainNames

foreach ($domainName in $backendDomainNames) {
    $domainPom = Join-Path $backendDomainsRoot "$domainName/pom.xml"
    if (-not (Test-Path -LiteralPath $domainPom -PathType Leaf)) {
        Add-Violation "后端领域缺少 pom.xml: $domainName"
    } else {
        [xml]$modulePom = Get-Content -Encoding utf8 -LiteralPath $domainPom -Raw
        if ((Get-PomValue $modulePom.DocumentElement 'artifactId') -cne "smart-manage-domain-$domainName") {
            Add-Violation "领域 artifactId 必须为 smart-manage-domain-$domainName"
        }
    }
    $migrationDeclaration = Join-Path $backendDomainsRoot "$domainName/src/main/resources/META-INF/smart-manage/migration.properties"
    if (-not (Test-Path -LiteralPath $migrationDeclaration -PathType Leaf)) {
        Add-Violation "后端领域缺少迁移声明: $domainName"
    } else {
        $properties = Get-Content -Encoding utf8 -LiteralPath $migrationDeclaration -Raw | ConvertFrom-StringData
        if ($properties.id -cne $domainName) {
            Add-Violation "领域迁移 id 必须与目录名一致: $domainName"
        }
    }
    $frontendHome = Join-Path $frontendDomainsRoot "$domainName/applicationHomes.ts"
    if (-not (Test-Path -LiteralPath $frontendHome -PathType Leaf)) {
        Add-Violation "前端领域缺少 applicationHomes.ts: $domainName"
    }
}

[xml]$rootPom = Get-Content -Encoding utf8 -LiteralPath (Join-Path $resolvedRoot 'smart-manage-server/pom.xml') -Raw
$rootModules = @($rootPom.project.modules.module | ForEach-Object { [string]$_ })
if ('platform' -cnotin $rootModules) { Add-Violation '后端父 POM 必须装配 platform 模块' }
if ('domains' -cnotin $rootModules) { Add-Violation '后端父 POM 必须默认装配 domains 聚合模块' }
if ('app' -cnotin $rootModules) { Add-Violation '后端父 POM 必须装配唯一可运行的 app 模块' }
if ('bootstrap' -in $rootModules) { Add-Violation '后端父 POM 不得保留旧 bootstrap 模块' }

[xml]$appPom = Get-Content -Encoding utf8 -LiteralPath (Join-Path $resolvedRoot 'smart-manage-server/app/pom.xml') -Raw
$appArtifactId = [string]$appPom.project.artifactId
if ($appArtifactId -cne 'smart-manage-app') { Add-Violation 'app artifactId 必须为 smart-manage-app' }
$appArtifacts = @($appPom.project.dependencies.dependency | ForEach-Object { [string]$_.artifactId })
if ('smart-manage-platform' -cnotin $appArtifacts) { Add-Violation 'app 必须依赖 smart-manage-platform' }
$aggregation = @($appPom.project.dependencies.dependency | Where-Object { $_.artifactId -ceq 'smart-manage-domains' })
if ($aggregation.Count -ne 1 -or (Get-PomValue $aggregation[0] 'groupId') -cne 'top.chekfu' -or
    (Get-PomValue $aggregation[0] 'type') -cne 'pom' -or
    (Get-PomValue $aggregation[0] 'scope') -cnotin @('', 'compile', 'runtime')) {
    Add-Violation 'app 必须在运行时依赖 smart-manage-domains 聚合模块，类型为 pom'
}
$directDomainDependencies = @($appArtifacts | Where-Object { $_ -like 'smart-manage-domain-*' })
if ($directDomainDependencies.Count -gt 0) {
    Add-Violation "app 不得逐个依赖业务领域: $($directDomainDependencies -join ',')"
}

if ($violations.Count -gt 0) {
    Write-Host "Domain assembly verification failed with $($violations.Count) violation(s):" -ForegroundColor Red
    foreach ($violation in $violations) { Write-Host "- $violation" -ForegroundColor Red }
    exit 1
}

Write-Host "Domain assembly verification passed: sys + [$($backendDomainNames -join ',')]." -ForegroundColor Green
