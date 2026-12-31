[CmdletBinding(SupportsShouldProcess)]
param([string]$OutputDirectory)

$ErrorActionPreference = 'Stop'
$taskServer = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$taskWorkspace = Split-Path -Parent $taskServer
if (-not $OutputDirectory) { $OutputDirectory = Join-Path $taskWorkspace 'intranet-delivery' }
$taskOutput = [IO.Path]::GetFullPath($OutputDirectory).TrimEnd('\')
if ((Split-Path -Parent $taskOutput) -ne $taskWorkspace -or
    (Split-Path -Leaf $taskOutput) -in @('component-hub-server', 'component-hub-web', 'test-data', '.git', '.idea', '.run')) {
    throw 'OutputDirectory must be a new direct child of the workspace, outside source and test-data directories.'
}
if (Test-Path -LiteralPath $taskOutput) {
    if ((Get-Item -LiteralPath $taskOutput -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'OutputDirectory cannot be a link.' }
    if (@(Get-ChildItem -LiteralPath $taskOutput -Force).Count -gt 0) { throw 'OutputDirectory must be empty.' }
}
$taskJar = Join-Path $taskServer 'target\component-hub-server-0.1.0-SNAPSHOT.jar'
$taskDist = Join-Path $taskWorkspace 'component-hub-web\dist'
if (-not (Test-Path -LiteralPath $taskJar -PathType Leaf) -or -not (Test-Path -LiteralPath (Join-Path $taskDist 'index.html') -PathType Leaf)) {
    throw 'Build the backend JAR and frontend dist before exporting.'
}
function Assert-CurrentArtifact([string]$Artifact, [string[]]$Inputs) {
    $taskArtifactTime = (Get-Item -LiteralPath $Artifact).LastWriteTimeUtc
    foreach ($taskInput in $Inputs) {
        $taskFiles = Get-ChildItem -LiteralPath $taskInput -File -Recurse
        if ($taskFiles | Where-Object LastWriteTimeUtc -gt $taskArtifactTime | Select-Object -First 1) {
            throw "Artifact is older than source inputs. Rebuild before export: $Artifact"
        }
    }
}
Assert-CurrentArtifact $taskJar @((Join-Path $taskServer 'src\main'), (Join-Path $taskServer 'pom.xml'))
$taskWeb = Join-Path $taskWorkspace 'component-hub-web'
Assert-CurrentArtifact (Join-Path $taskDist 'index.html') @(
    (Join-Path $taskWeb 'src'), (Join-Path $taskWeb 'public'), (Join-Path $taskWeb 'scripts'),
    (Join-Path $taskWeb 'package.json'), (Join-Path $taskWeb 'package-lock.json'), (Join-Path $taskWeb 'vite.config.ts'))

# Only explicit production files are copied. No test-data, dependencies, local credentials or build caches.
$taskFiles = @(
    'component-hub-server\target\component-hub-server-0.1.0-SNAPSHOT.jar',
    'component-hub-server\docs\component-preview.md',
    'component-hub-server\docs\系统使用手册.md',
    'component-hub-server\docs\开发体验评审.md',
    'component-hub-server\docs\系统使用手册.pdf',
    'component-hub-server\docs\images\guide\login.png',
    'component-hub-server\docs\images\guide\library.png',
    'component-hub-server\docs\images\guide\library-detail.png',
    'component-hub-server\docs\images\guide\component-finder.png',
    'component-hub-server\docs\images\guide\preview-code.png',
    'component-hub-server\docs\images\guide\example.png',
    'component-hub-server\docs\images\guide\admin.png',
    'component-hub-server\docs\images\guide\editor.png',
    'component-hub-server\docs\images\guide\ai-import.png',
    'component-hub-server\docs\images\guide\ai-progress.png',
    'component-hub-server\docs\images\guide\auto-scan.png',
    'component-hub-server\docs\images\guide\preview-settings.png',
    'component-hub-server\docs\reliability.md',
    'component-hub-server\docs\refactoring.md',
    'component-hub-server\docs\user-management.md',
    'component-hub-server\docs\file-layout.md',
    'component-hub-server\config\preview-style-tools\package.json',
    'component-hub-server\config\preview-style-tools\package-lock.json',
    'component-hub-server\db\oracle\README.md',
    'component-hub-server\db\oracle\rollback.sql',
    'component-hub-server\db\oracle\ddl.sql',
    'component-hub-server\db\oracle\dml_prod.sql',
    'component-hub-server\db\oracle\clear.sql',
    'component-hub-server\deploy\production\prepare-reliability.sql',
    'component-hub-server\deploy\production\prepare-auto-scan.sql',
    'component-hub-server\deploy\production\preview-sandbox.sh',
    'component-hub-server\config\model-execution.example.properties'
)
$taskFiles += Get-ChildItem -LiteralPath (Join-Path $taskServer 'config') -File -Filter '*.example.yml' |
    ForEach-Object { $_.FullName.Substring($taskWorkspace.Length + 1) }
$taskFiles += @('README.md', 'application-prod.example.yml', 'component-hub.service', 'nginx.conf',
    'start.sh', 'component-hub.logrotate',
    'GeneratePasswordHash.java',
    'New-IntranetDelivery.ps1') | ForEach-Object { 'component-hub-server\deploy\production\' + $_ }
$taskFiles += Get-ChildItem -LiteralPath $taskDist -File -Recurse |
    ForEach-Object { $_.FullName.Substring($taskWorkspace.Length + 1) }
foreach ($taskRelative in $taskFiles) {
    $taskSource = Join-Path $taskWorkspace $taskRelative
    $taskDestination = [IO.Path]::GetFullPath((Join-Path $taskOutput $taskRelative))
    if (-not $taskDestination.StartsWith($taskOutput + '\', [StringComparison]::OrdinalIgnoreCase)) { throw 'Delivery path escapes output directory.' }
    if ($PSCmdlet.ShouldProcess($taskDestination, 'Copy production delivery file')) {
        New-Item -ItemType Directory -Path (Split-Path -Parent $taskDestination) -Force | Out-Null
        Copy-Item -LiteralPath $taskSource -Destination $taskDestination
    }
}
if (-not $WhatIfPreference) { Write-Output "Delivery prepared: $taskOutput" }
