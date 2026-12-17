$ErrorActionPreference = 'Stop'
$backendRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$workspaceRoot = Split-Path $backendRoot -Parent
$runtimeRoot = Join-Path $workspaceRoot '.qa/zoom-local-20261217'
$frontendRoot = Join-Path $workspaceRoot 'the-ielts-spells-frontend'
$javaRoot = 'C:\Program Files\Java\jdk-21'
$env:JAVA_HOME = $javaRoot
$env:ZOOM_LOCAL_RUNTIME = $runtimeRoot

foreach ($port in @(8096,8097,8098,5186)) {
    if (Get-NetTCPConnection -State Listen -LocalPort $port -ErrorAction SilentlyContinue) { throw "Port $port is already in use. Stop this Zoom local workspace before restarting." }
}
& python (Join-Path $PSScriptRoot 'initialize_runtime.py')
if ($LASTEXITCODE -ne 0) { throw 'Could not prepare local runtime.' }
$zoomOwner = [System.Security.Principal.WindowsIdentity]::GetCurrent().Name
& icacls $runtimeRoot /inheritance:r /grant:r "${zoomOwner}:(OI)(CI)F" *> $null

$container = 'ielts-zoom-local-20261217'
$exists = & docker container ls -a --filter "name=^/$container$" --format '{{.Names}}'
if ($exists -eq $container) {
    $owner = & docker inspect --format '{{index .Config.Labels "owner"}}' $container
    if ($owner -ne 'codex-zoom-local') { throw 'Container belongs to another workflow.' }
    & docker start $container *> $null
} else {
    & docker run -d --name $container --label owner=codex-zoom-local --env-file (Join-Path $runtimeRoot 'docker.env') -p 127.0.0.1:55446:5432 --mount type=volume,source=ielts-zoom-local-20261217-data,target=/var/lib/postgresql/data postgres:16-alpine *> $null
    if ($LASTEXITCODE -ne 0) { throw 'Could not start Zoom-only PostgreSQL.' }
}

$classpathFile = Join-Path $runtimeRoot 'classpath.txt'
if (-not (Test-Path -LiteralPath $classpathFile)) {
    Push-Location $backendRoot
    try { & mvn dependency:build-classpath '-DincludeScope=test' "-Dmdep.outputFile=$classpathFile" *> (Join-Path $runtimeRoot 'classpath-build.log') }
    finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw 'Could not resolve local harness classpath.' }
}
$classes = Join-Path $backendRoot 'target-zoom-verification/classes'
if (-not (Test-Path -LiteralPath (Join-Path $classes 'com/theieltsspells/attendance/application/ZoomConnectionService.class'))) { throw 'Compile the verified Zoom backend into target-zoom-verification first.' }
$localClasses = Join-Path $runtimeRoot 'classes'
New-Item -ItemType Directory -Path $localClasses -Force *> $null
$dependencies = (Get-Content -LiteralPath $classpathFile -Raw).Trim()
$compilePath = "$classes;$dependencies"
& (Join-Path $javaRoot 'bin/javac.exe') -proc:none -encoding UTF-8 --release 21 -cp $compilePath -d $localClasses (Join-Path $backendRoot 'src/test/java/com/theieltsspells/NonFinancialIntegrationApplication.java') (Join-Path $PSScriptRoot 'ZoomLocalApplication.java')
if ($LASTEXITCODE -ne 0) { throw 'Local-only launcher compilation failed.' }

$processes = [System.Collections.Generic.List[object]]::new()
function Start-ZoomProcess([string]$Name,[string]$File,[string[]]$Arguments,[string]$Directory) {
    $p = Start-Process -FilePath $File -ArgumentList $Arguments -WorkingDirectory $Directory -WindowStyle Hidden -RedirectStandardOutput (Join-Path $runtimeRoot "$Name.stdout.log") -RedirectStandardError (Join-Path $runtimeRoot "$Name.stderr.log") -PassThru
    $processes.Add(@{name=$Name;pid=$p.Id;started=$p.StartTime.ToUniversalTime().ToString('o')})
    $processes | ConvertTo-Json -Depth 3 | Set-Content -LiteralPath (Join-Path $runtimeRoot 'processes.json')
}
$pythonPath = (Get-Command python).Source
$servicePath = Join-Path $PSScriptRoot 'local_services.py'
Start-ZoomProcess 'auth' $pythonPath @('-u',"`"$servicePath`"",'auth','--directory',"`"$runtimeRoot`"") $backendRoot
Start-ZoomProcess 'webhook' $pythonPath @('-u',"`"$servicePath`"",'webhook','--directory',"`"$runtimeRoot`"") $backendRoot
Start-ZoomProcess 'backend' (Join-Path $javaRoot 'bin/java.exe') @('-Xmx768m','-Dfile.encoding=UTF-8','-cp',"`"$localClasses;$classes;$dependencies`"",'com.theieltsspells.zoomlocal.ZoomLocalApplication') $backendRoot
$env:VITE_API_URL = 'http://127.0.0.1:8096/api/v1'
$env:VITE_SUPABASE_URL = 'http://127.0.0.1:8098'
$env:VITE_SUPABASE_ANON_KEY = 'zoom-local-public-only'
$vitePath = Join-Path $frontendRoot 'apps/management-web/node_modules/vite/bin/vite.js'
Start-ZoomProcess 'frontend' (Get-Command node).Source @("`"$vitePath`"",'--configLoader','runner','--host','127.0.0.1','--port','5186','--strictPort') (Join-Path $frontendRoot 'apps/management-web')
Write-Output 'Zoom local processes started. UI: http://127.0.0.1:5186/settings/zoom'
Write-Output "Local login details: $runtimeRoot\LOCAL_LOGIN.txt"
