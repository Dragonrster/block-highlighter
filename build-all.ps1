param(
    [string[]]$Versions = @(
        "26.4.1", "26.3", "26.2", "26.1.2",
        "1.21.11", "1.21.10", "1.21.8", "1.21.5", "1.21.4", "1.21.1",
        "1.20.6", "1.20.4", "1.20.1",
        "1.19.4", "1.19.2",
        "1.18.2", "1.17.1", "1.16.5"
    )
)

$ErrorActionPreference = "Stop"
Set-Location $PSScriptRoot

$failed = @()
foreach ($v in $Versions) {
    Write-Host "=== Building Minecraft $v ===" -ForegroundColor Cyan
    .\gradlew.bat collectDist "-Pmc=$v" --console=plain
    if ($LASTEXITCODE -ne 0) {
        Write-Host "FAILED: $v" -ForegroundColor Red
        $failed += $v
    }
}

if ($failed.Count -gt 0) {
    Write-Host "Build failed for: $($failed -join ', ')" -ForegroundColor Red
    exit 1
}

Write-Host "All $($Versions.Count) versions built into dist/." -ForegroundColor Green
