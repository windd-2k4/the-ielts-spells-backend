$ErrorActionPreference = 'Stop'
$backendRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$runtimeRoot = Join-Path (Split-Path $backendRoot -Parent) '.qa/zoom-local-20261217'
$proxyReady = $false
for ($attempt=0; $attempt -lt 20; $attempt++) {
    if (Get-NetTCPConnection -State Listen -LocalPort 8097 -ErrorAction SilentlyContinue) { $proxyReady=$true; break }
    Start-Sleep -Milliseconds 500
}
if (-not $proxyReady) { throw 'Start-ZoomLocal.ps1 must be running first.' }
$manifest = Join-Path $runtimeRoot 'processes.json'
$processes = @(Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json)
$existing = $processes | Where-Object { $_.name -eq 'tunnel' } | Select-Object -Last 1
$running = if ($existing) { Get-Process -Id $existing.pid -ErrorAction SilentlyContinue } else { $null }
if (-not ($running -and $running.StartTime.ToUniversalTime().Ticks -eq ([datetime]$existing.started).ToUniversalTime().Ticks)) {
    if (Get-NetTCPConnection -State Listen -LocalPort 4040 -ErrorAction SilentlyContinue) { throw 'Another local tunnel agent is using port 4040. Its process has been preserved.' }
    $ngrok = Get-Command ngrok -ErrorAction Stop
    $p = Start-Process -FilePath $ngrok.Source -ArgumentList @('http','http://127.0.0.1:8097','--inspect=false',"--log=$runtimeRoot\ngrok.log",'--log-format=json') -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtimeRoot 'ngrok.stdout.log') -RedirectStandardError (Join-Path $runtimeRoot 'ngrok.stderr.log') -PassThru
    $processes = @($processes | Where-Object { $_.name -ne 'tunnel' })
    $processes += @{name='tunnel';pid=$p.Id;started=$p.StartTime.ToUniversalTime().ToString('o')}
    $processes | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $manifest
}
$tunnel = $null
for ($attempt=0; $attempt -lt 20; $attempt++) {
    try {
        $status = Invoke-RestMethod 'http://127.0.0.1:4040/api/tunnels'
        $tunnel = $status.tunnels | Where-Object {$_.config.addr -eq 'http://127.0.0.1:8097' -and $_.public_url.StartsWith('https://')} | Select-Object -First 1
        if ($tunnel) { break }
    } catch { }
    Start-Sleep -Milliseconds 500
}
if (-not $tunnel) { throw 'Tunnel is not ready. Check the local ngrok stderr log; no other tunnel process was stopped.' }
$webhookUrl = $tunnel.public_url + '/api/v1/webhooks/zoom'
@{baseUrl=$tunnel.public_url;webhookUrl=$webhookUrl} | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeRoot 'tunnel.json')
Write-Output "Zoom webhook URL: $webhookUrl"
Write-Output 'Only POST /api/v1/webhooks/zoom is forwarded. Management, login and other APIs are not exposed.'
