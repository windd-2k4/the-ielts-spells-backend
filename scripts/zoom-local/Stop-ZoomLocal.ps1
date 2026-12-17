$ErrorActionPreference = 'Stop'
$runtimeRoot = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) '../.qa/zoom-local-20261217'
$runtimeRoot = (Resolve-Path $runtimeRoot).Path
$manifest = Join-Path $runtimeRoot 'processes.json'
if (Test-Path -LiteralPath $manifest) {
    foreach ($entry in @(Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json)) {
        $p = Get-Process -Id $entry.pid -ErrorAction SilentlyContinue
        if ($p -and $p.StartTime.ToUniversalTime().Ticks -eq ([datetime]$entry.started).ToUniversalTime().Ticks) { Stop-Process -Id $entry.pid }
    }
}
$owner = docker inspect --format '{{index .Config.Labels "owner"}}' ielts-zoom-local-20261217 2>$null
if ($owner -eq 'codex-zoom-local') { docker stop ielts-zoom-local-20261217 *> $null }
Write-Output 'Stopped only this Zoom local workspace. Database volume and saved Zoom configuration retained.'
