[CmdletBinding()]
param()

$ErrorActionPreference = "Stop"
$staffEnvironmentPath = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot "..\.env.local"))
if (-not (Test-Path -LiteralPath $staffEnvironmentPath)) {
    throw "Backend .env.local was not found."
}

Write-Host "Enter the Gmail App Password for staff invitation email. Input is hidden."
Write-Host "This updates only STAFF_INVITATION_MAIL_PASSWORD in backend .env.local."
$staffSecurePassword = Read-Host "Gmail App Password" -AsSecureString
$staffPasswordPointer = [IntPtr]::Zero
try {
    $staffPasswordPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($staffSecurePassword)
    $staffPasswordText = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($staffPasswordPointer) -replace '\s', ''
    if ($staffPasswordText -notmatch '^[A-Za-z0-9]{16}$') {
        throw "Expected a 16-character Gmail App Password. No file was changed."
    }
    $staffEnvironment = [IO.File]::ReadAllText($staffEnvironmentPath)
    $staffPasswordLine = "STAFF_INVITATION_MAIL_PASSWORD=$staffPasswordText"
    if ($staffEnvironment -match '(?m)^STAFF_INVITATION_MAIL_PASSWORD=') {
        $staffEnvironment = [regex]::Replace($staffEnvironment, '(?m)^STAFF_INVITATION_MAIL_PASSWORD=[^\r\n]*', $staffPasswordLine)
    } else {
        $staffEnvironment = $staffEnvironment.TrimEnd("`r", "`n") + "`n" + $staffPasswordLine + "`n"
    }
    [IO.File]::WriteAllText($staffEnvironmentPath, $staffEnvironment, [Text.UTF8Encoding]::new($false))
    Write-Host "Staff mail App Password saved locally. No email was sent."
} finally {
    if ($staffPasswordPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($staffPasswordPointer)
    }
    $staffPasswordText = $null
    $staffPasswordLine = $null
    $staffEnvironment = $null
    if ($staffSecurePassword) { $staffSecurePassword.Dispose() }
}
