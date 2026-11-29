param(
    [string]$BaseSha = $env:MIGRATION_BASE_SHA
)

$ErrorActionPreference = "Stop"
$migrationDirectory = "src/main/resources/db/migration"
$versionPattern = '^V(?<version>\d{3,})__(?<description>[a-z0-9][a-z0-9_]*)\.sql$'

Push-Location (git rev-parse --show-toplevel)
try {
    $migrations = Get-ChildItem $migrationDirectory -File -Filter "V*.sql"
    $invalidNames = $migrations | Where-Object { $_.Name -notmatch $versionPattern }
    if ($invalidNames) {
        throw "Invalid Flyway filename(s): $($invalidNames.Name -join ', ')"
    }

    $versions = $migrations | ForEach-Object {
        if ($_.Name -notmatch $versionPattern) { return }
        [pscustomobject]@{ Version = [int]$Matches.version; Name = $_.Name }
    }
    $duplicates = $versions | Group-Object Version | Where-Object Count -gt 1
    if ($duplicates) {
        $details = $duplicates | ForEach-Object { "V$($_.Name): $(($_.Group.Name) -join ', ')" }
        throw "Duplicate Flyway version(s): $($details -join '; ')"
    }

    if ([string]::IsNullOrWhiteSpace($BaseSha)) {
        git rev-parse --verify origin/wind 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $BaseSha = (git merge-base HEAD origin/wind).Trim() }
    }
    if ([string]::IsNullOrWhiteSpace($BaseSha)) {
        Write-Output "Flyway guard passed: $($versions.Count) unique migration(s); no comparison base supplied."
        exit 0
    }

    git cat-file -e "$BaseSha`^{commit}" 2>$null
    if ($LASTEXITCODE -ne 0) { throw "Migration comparison base is not available: $BaseSha" }

    $baseVersions = git ls-tree -r --name-only $BaseSha -- $migrationDirectory |
        ForEach-Object { [IO.Path]::GetFileName($_) } |
        Where-Object { $_ -match $versionPattern } |
        ForEach-Object { [int]([regex]::Match($_, $versionPattern).Groups['version'].Value) }
    $baseMax = if ($baseVersions) { [int](($baseVersions | Measure-Object -Maximum).Maximum) } else { 0 }

    $added = @()
    $changes = git diff --name-status $BaseSha HEAD -- $migrationDirectory
    foreach ($line in $changes) {
        $parts = $line -split "`t"
        $status = $parts[0]
        $paths = $parts[1..($parts.Length - 1)]
        $versionedPaths = $paths | Where-Object { [IO.Path]::GetFileName($_) -match '^V\d+__.*\.sql$' }
        if (-not $versionedPaths) { continue }
        if ($status -ne 'A') {
            throw "Applied Flyway migrations are immutable; only new files are allowed. Change: $line"
        }
        $added += $versionedPaths
    }

    foreach ($path in $added) {
        $name = [IO.Path]::GetFileName($path)
        if ($name -notmatch $versionPattern) { throw "Invalid new Flyway filename: $name" }
        $version = [int]$Matches.version
        if ($version -le $baseMax) {
            throw "New migration $name must be newer than the base maximum V$('{0:D3}' -f $baseMax)."
        }
    }

    Write-Output "Flyway guard passed: $($versions.Count) unique migration(s); $($added.Count) new migration(s); base max V$('{0:D3}' -f $baseMax)."
}
finally {
    Pop-Location
}
