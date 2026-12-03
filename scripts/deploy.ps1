param(
    [Parameter(Mandatory)][ValidateSet('Deploy', 'Verify')][string]$Action,
    [Parameter(Mandatory)][string]$DeployDir,
    [Parameter(Mandatory)][ValidateSet('dev', 'test')][string]$Environment,
    [switch]$SimulateBadConfig
)

$ErrorActionPreference = 'Stop'
$project = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$root = [IO.Path]::GetFullPath($DeployDir)
if (-not [IO.Path]::IsPathRooted($DeployDir) -or $root -eq [IO.Path]::GetPathRoot($root) -or
    $root -eq $project -or $root.StartsWith("$project\", [StringComparison]::OrdinalIgnoreCase)) {
    throw 'DEPLOY_DIR must be an absolute directory outside the project.'
}

$jar = Join-Path $root 'application.jar'
$config = Join-Path $root 'config'
$backup = Join-Path $root 'backup'
$pending = Join-Path $root '.pending'
$previousJar = Join-Path $backup 'previous-application.jar'
$previousConfig = Join-Path $backup 'config'
$fileNames = 'dev.properties', 'test.properties'

function Restore-Deployment {
    if (Test-Path -LiteralPath (Join-Path $pending 'has-previous')) {
        Copy-Item -LiteralPath $previousJar -Destination $jar -Force
        foreach ($name in $fileNames) {
            Copy-Item -LiteralPath (Join-Path $previousConfig $name) -Destination (Join-Path $config $name) -Force
        }
        Write-Host "Rollback restored previous JAR and configuration. SHA256=$((Get-FileHash $jar).Hash)"
    } else {
        foreach ($path in @($jar) + @($fileNames | ForEach-Object { Join-Path $config $_ })) {
            if (Test-Path -LiteralPath $path) { Remove-Item -LiteralPath $path -Force }
        }
        Write-Host 'First deployment failed. Candidate removed.'
    }
    Remove-Item -LiteralPath $pending -Recurse -Force
}

if ($Action -eq 'Deploy') {
    if (Test-Path -LiteralPath $pending) {
        Write-Host 'Recovering an interrupted deployment.'
        Restore-Deployment
    }
    $artifact = Join-Path $project 'target/cinema-system-1.0-SNAPSHOT.jar'
    if (-not (Test-Path -LiteralPath $artifact -PathType Leaf)) {
        throw "Package artifact is missing: $artifact"
    }
    New-Item -ItemType Directory -Force -Path $config, $previousConfig | Out-Null
    $incoming = Join-Path $root '.incoming'
    New-Item -ItemType Directory -Force -Path $incoming | Out-Null
    Copy-Item -LiteralPath $artifact -Destination (Join-Path $incoming 'application.jar') -Force
    foreach ($name in $fileNames) {
        Copy-Item -LiteralPath (Join-Path $project "config/$name") -Destination (Join-Path $incoming $name) -Force
    }
    if ($SimulateBadConfig) {
        Add-Content -LiteralPath (Join-Path $incoming "$Environment.properties") 'cinema.capacity=0'
    }

    $hasPrevious = Test-Path -LiteralPath $jar -PathType Leaf
    if ($hasPrevious) {
        Copy-Item -LiteralPath $jar -Destination $previousJar -Force
        foreach ($name in $fileNames) {
            Copy-Item -LiteralPath (Join-Path $config $name) -Destination (Join-Path $previousConfig $name) -Force
        }
    }
    New-Item -ItemType Directory -Path $pending | Out-Null
    if ($hasPrevious) { New-Item -ItemType File -Path (Join-Path $pending 'has-previous') | Out-Null }
    try {
        Copy-Item -LiteralPath (Join-Path $incoming 'application.jar') -Destination $jar -Force
        foreach ($name in $fileNames) {
            Copy-Item -LiteralPath (Join-Path $incoming $name) -Destination (Join-Path $config $name) -Force
        }
        Write-Host "Deployed JAR and profiles to $root. SHA256=$((Get-FileHash $jar).Hash)"
    } catch {
        Restore-Deployment
        throw
    }
    return
}

if (-not (Test-Path -LiteralPath $pending)) {
    throw 'No deployment awaits verification.'
}
try {
    $profile = Join-Path $config "$Environment.properties"
    $output = & java "-Dapp.config=$profile" -jar $jar
    $code = $LASTEXITCODE
    $output | Write-Host
    if ($code -ne 0 -or -not ($output -match "SMOKE_OK environment=$Environment capacity=\d+ holdMinutes=\d+")) {
        throw "Smoke test failed for $Environment (exit $code)."
    }
    if ($env:CINEMA_CANCEL_KEY -and -not ($output -match 'Cancellation credential verified')) {
        throw 'Cancellation credential check did not run.'
    }
} catch {
    Restore-Deployment
    throw
}
Remove-Item -LiteralPath $pending -Recurse -Force
Write-Host "Deployment verified: $Environment"
