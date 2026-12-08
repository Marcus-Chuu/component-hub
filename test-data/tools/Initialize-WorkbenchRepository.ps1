param([string]$Destination)

$ErrorActionPreference = 'Stop'
$taskDataRoot = [IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
$taskWorkspace = Split-Path -Parent $taskDataRoot
$taskTemplate = Join-Path $taskDataRoot 'examples\workbench'
if (-not $Destination) { $Destination = Join-Path $taskDataRoot 'repositories\workbench' }
$taskDestination = [IO.Path]::GetFullPath($Destination)
if (-not $taskDestination.StartsWith($taskWorkspace + '\', [StringComparison]::OrdinalIgnoreCase)) {
    throw 'Destination must be a child directory of this workspace.'
}
if ($taskDestination.StartsWith($taskTemplate + '\', [StringComparison]::OrdinalIgnoreCase) -or $taskDestination -eq $taskTemplate) {
    throw 'Do not initialize inside the canonical source template.'
}
if (Test-Path -LiteralPath $taskDestination) {
    if ((Get-Item -LiteralPath $taskDestination).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Destination must not be a link.' }
    if (@(Get-ChildItem -LiteralPath $taskDestination -Force).Count -gt 0) {
        throw 'Destination is not empty. Existing repositories are never overwritten; choose a new empty path or archive it first.'
    }
}
Get-Command git -ErrorAction Stop | Out-Null
New-Item -ItemType Directory -Path $taskDestination -Force | Out-Null
# Copy shipped source only, never installed dependencies or build output.
$taskFiles = @('.gitignore', 'package.json', 'package-lock.json', 'index.html', 'tsconfig.json', 'vite.config.ts', 'README.md', 'src', 'docs', 'packages')
foreach ($taskFile in $taskFiles) {
    Copy-Item -LiteralPath (Join-Path $taskTemplate $taskFile) -Destination $taskDestination -Recurse
}
& git -C $taskDestination init -b main
if ($LASTEXITCODE -ne 0) { throw 'git init failed' }
& git -C $taskDestination add -- .
if ($LASTEXITCODE -ne 0) { throw 'git add failed' }
& git -C $taskDestination -c user.name='Component Hub Demo' -c user.email='demo@example.invalid' commit -m 'Initialize runnable Workbench frontend sample'
if ($LASTEXITCODE -ne 0) { throw 'git commit failed' }
Write-Output "Repository ready: $taskDestination"
Write-Output "Next: cd '$taskDestination'; npm ci; npm run dev"
