# Installs wifi-iiitk for the current user. No administrator rights needed.
# Wrapped so that piping it into iex leaves nothing behind in your terminal session.
& {
    $ErrorActionPreference = 'Stop'
    $raw = 'https://raw.githubusercontent.com/nevil-sanish/wifi-iiitk/main/windows'
    $folder = Join-Path $env:LOCALAPPDATA 'wifi-iiitk'
    $script = Join-Path $folder 'wifi-iiitk.ps1'

    if (-not (Test-Path (Join-Path $env:SystemRoot 'System32\curl.exe'))) {
        throw 'wifi-iiitk needs Windows 10 (1803 or newer) or Windows 11.'
    }
    New-Item -ItemType Directory -Force $folder | Out-Null
    if (Test-Path $script) { & powershell -NoProfile -ExecutionPolicy Bypass -File $script off | Out-Null }

    if ($PSScriptRoot -and (Test-Path (Join-Path $PSScriptRoot 'wifi-iiitk.ps1'))) {
        Copy-Item (Join-Path $PSScriptRoot 'wifi-iiitk.ps1') $script -Force
    } else {
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
        Invoke-WebRequest "$raw/wifi-iiitk.ps1" -OutFile $script -UseBasicParsing
    }
    Set-Content (Join-Path $folder 'wifi-iiitk.cmd') '@powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0wifi-iiitk.ps1" %*' -Encoding ASCII

    $path = [Environment]::GetEnvironmentVariable('Path', 'User')
    if (($path -split ';') -notcontains $folder) {
        [Environment]::SetEnvironmentVariable('Path', (@($path -split ';' | Where-Object { $_ }) + $folder) -join ';', 'User')
    }
    $env:Path += ";$folder"

    if (-not (Test-Path (Join-Path $folder 'login.xml'))) {
        & powershell -NoProfile -ExecutionPolicy Bypass -File $script login
    }
    & powershell -NoProfile -ExecutionPolicy Bypass -File $script on
    'Installed. Open a new terminal and try: wifi-iiitk status'
}
