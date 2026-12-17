$ErrorActionPreference = 'Stop'
$backendRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$runtimeRoot = Join-Path (Split-Path $backendRoot -Parent) '.qa/zoom-main-local-5174'
New-Item -ItemType Directory -Path $runtimeRoot -Force | Out-Null
$manifest = Join-Path $runtimeRoot 'webhook-processes.json'
$processes = if (Test-Path -LiteralPath $manifest) { @(Get-Content -LiteralPath $manifest -Raw | ConvertFrom-Json) } else { @() }
function Get-OwnedProcess($name) {
    $entry = $processes | Where-Object { $_.name -eq $name } | Select-Object -Last 1
    if ($entry) {
        $candidate = Get-Process -Id $entry.pid -ErrorAction SilentlyContinue
        if ($candidate -and $candidate.StartTime.ToUniversalTime().Ticks -eq ([datetime]$entry.started).ToUniversalTime().Ticks) { return $candidate }
    }
    return $null
}
if (-not (Get-OwnedProcess 'relay')) {
    if (Get-NetTCPConnection -State Listen -LocalPort 8097 -ErrorAction SilentlyContinue) { throw 'Port 8097 is in use. The existing process was preserved.' }
    $python = (Get-Command python -ErrorAction Stop).Source
    $relay = Join-Path $PSScriptRoot 'webhook_relay.py'
    $p = Start-Process -FilePath $python -ArgumentList @("`"$relay`"", '--backend-port', '8081', '--port', '8097') -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtimeRoot 'relay.stdout.log') -RedirectStandardError (Join-Path $runtimeRoot 'relay.stderr.log') -PassThru
    $processes = @($processes | Where-Object { $_.name -ne 'relay' })
    $processes += @{ name='relay'; pid=$p.Id; started=$p.StartTime.ToUniversalTime().ToString('o') }
    $processes | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $manifest
}
if (-not (Get-OwnedProcess 'tunnel')) {
    if (Get-NetTCPConnection -State Listen -LocalPort 4040 -ErrorAction SilentlyContinue) { throw 'Another tunnel agent is running on port 4040. It was preserved.' }
    $ngrok = (Get-Command ngrok -ErrorAction Stop).Source
    $p = Start-Process -FilePath $ngrok -ArgumentList @('http','http://127.0.0.1:8097','--inspect=false',"--log=$runtimeRoot\ngrok.log",'--log-format=json') -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtimeRoot 'ngrok.stdout.log') -RedirectStandardError (Join-Path $runtimeRoot 'ngrok.stderr.log') -PassThru
    $processes = @($processes | Where-Object { $_.name -ne 'tunnel' })
    $processes += @{ name='tunnel'; pid=$p.Id; started=$p.StartTime.ToUniversalTime().ToString('o') }
    $processes | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath $manifest
}
$tunnel = $null
for ($attempt=0; $attempt -lt 20; $attempt++) {
    try {
        $state = Invoke-RestMethod 'http://127.0.0.1:4040/api/tunnels'
        $tunnel = $state.tunnels | Where-Object { $_.config.addr -eq 'http://127.0.0.1:8097' -and $_.public_url.StartsWith('https://') } | Select-Object -First 1
        if ($tunnel) { break }
    } catch { }
    Start-Sleep -Milliseconds 500
}
if (-not $tunnel) { throw 'Zoom tunnel is not ready. Check the private runtime logs.' }
@{ baseUrl=$tunnel.public_url; webhookUrl=($tunnel.public_url + '/api/v1/webhooks/zoom'); backendPort=8081 } | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $runtimeRoot 'tunnel.json')
Write-Output ('Zoom webhook: ' + $tunnel.public_url + '/api/v1/webhooks/zoom')
Write-Output 'Target: backend 8081. Only the exact Zoom webhook POST is forwarded.'
