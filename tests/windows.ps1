# Runs windows/wifi-iiitk.ps1 against a fake login page. Meant for the throwaway GitHub machine:
# it briefly trusts a test certificate authority and installs, then uninstalls, wifi-iiitk.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$temp = Join-Path ([IO.Path]::GetTempPath()) ([guid]::NewGuid())
New-Item -ItemType Directory $temp | Out-Null
$env:WIFI_IIITK_HOME = Join-Path $temp 'home'
$env:WIFI_IIITK_ANY_NETWORK = '1'
New-Item -ItemType Directory $env:WIFI_IIITK_HOME | Out-Null
$app = Join-Path $root 'windows\wifi-iiitk.ps1'
$script:bad = 0
$servers = @()

function Is($Name, $Ok, $Extra) { if ($Ok) { "ok    $Name" } else { "FAIL  $Name $Extra"; $script:bad = 1; Get-Content (Join-Path $state 'wrong') -ErrorAction SilentlyContinue } }
function Run($Command) { (& powershell -NoProfile -ExecutionPolicy Bypass -File $app $Command 2>&1 | Out-String).Trim() }
function Expect($Name, $Wanted) { $out = Run 'check'; Is $Name ($out.Contains($Wanted)) "got '$out'" }
function Save($Password) {
    $secure = ConvertTo-SecureString $Password -AsPlainText -Force
    New-Object System.Management.Automation.PSCredential('student', $secure) | Export-Clixml (Join-Path $env:WIFI_IIITK_HOME 'login.xml')
}
function Reset($Mode = 'normal') {
    foreach ($f in 'online', 'posts', 'kept', 'wrong') { Remove-Item (Join-Path $state $f) -ErrorAction SilentlyContinue }
    Set-Content (Join-Path $state 'mode') $Mode -Encoding ASCII
}
function Start-Portal($Certificate) {
    $script:state = Join-Path $temp $Certificate
    New-Item -ItemType Directory $state | Out-Null
    Reset
    $ports = Join-Path $state 'ports'
    $script:servers += Start-Process python -PassThru -NoNewWindow -RedirectStandardOutput $ports -ArgumentList @(
        "`"$root\tests\fake_portal.py`"", "`"$temp\$Certificate.pem`"", "`"$temp\$Certificate.key`"", "`"$state`"")
    foreach ($i in 1..100) { if ((Test-Path $ports) -and (Get-Item $ports).Length) { break }; Start-Sleep -Milliseconds 100 }
    Start-Sleep -Milliseconds 300
    $env:WIFI_IIITK_PROBE = "http://127.0.0.1:$((Get-Content $ports).Split(' ')[0])/generate_204"
}
function Posts { @(Get-Content (Join-Path $state 'posts') -ErrorAction SilentlyContinue) }

& 'C:\Program Files\Git\bin\bash.exe' "$($root -replace '\\','/')/tests/make_certs.sh" ($temp -replace '\\', '/')
$ca = Import-Certificate "$temp\ca.pem" -CertStoreLocation Cert:\LocalMachine\Root
$good = " p&ss=w%rd +$([char]0xe9)'`"`$x"
try {
    Start-Portal 'college'
    Save $good
    Expect 'signs in, with an awkward password' 'Signed in.'
    Expect 'notices it is already online' 'Online.'
    Is 'refreshes the session' (Test-Path (Join-Path $state 'kept'))
    Remove-Item (Join-Path $state 'online') -ErrorAction SilentlyContinue; Expect 'signs in again after a timeout' 'Signed in.'
    Is 'password only ever went over https' ((Posts) -notcontains 'http')
    Save 'wrong'; Reset; Expect 'reports a refused login' 'Login refused (1 of 3)'
    Save $good; Reset 'http'; Expect 'refuses a login form without https' 'not sent'
    Is 'sent nothing to it' ((Posts).Count -eq 0)
    Reset 'stranger'; Expect 'refuses a login page on another site' 'not sent'
    Is 'sent nothing to it' ((Posts).Count -eq 0)
    Reset 'other'; Expect 'leaves other login pages alone' 'different login page'
    Is 'password is not stored as plain text' (-not (Select-String -Path "$env:WIFI_IIITK_HOME\login.xml" -SimpleMatch 'w%rd' -Quiet))

    # The real installer, background process and uninstaller.
    Remove-Item Env:\WIFI_IIITK_HOME
    $folder = Join-Path $env:LOCALAPPDATA 'wifi-iiitk'
    New-Item -ItemType Directory -Force $folder | Out-Null
    Reset; Copy-Item (Join-Path $temp 'home\login.xml') $folder
    & (Join-Path $root 'windows\install.ps1') | Out-Null
    foreach ($i in 1..30) { if (Test-Path (Join-Path $state 'online')) { break }; Start-Sleep 1 }
    Is 'background process signs in by itself' (Test-Path (Join-Path $state 'online'))
    Remove-Item (Join-Path $state 'online') -ErrorAction SilentlyContinue
    foreach ($i in 1..80) { if (Test-Path (Join-Path $state 'online')) { break }; Start-Sleep 1 }
    Is 'background process signs in again after a timeout' (Test-Path (Join-Path $state 'online')) (Get-Content "$folder\log.txt" | Out-String)
    $status = & "$folder\wifi-iiitk.cmd" status | Out-String
    Is 'status shows it running' ($status -match 'Service:\s+active') $status
    $starts = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
    Is 'starts with Windows' ((Get-ItemProperty $starts).'wifi-iiitk')
    $background = Get-Content "$folder\pid"
    & "$folder\wifi-iiitk.cmd" uninstall | Out-Null
    Is 'uninstall removes everything' (-not (Test-Path $folder) -and -not (Get-ItemProperty $starts).'wifi-iiitk' -and
        -not (Get-Process -Id $background -ErrorAction SilentlyContinue))

    $env:WIFI_IIITK_HOME = Join-Path $temp 'home'
    Start-Portal 'impostor'; Save $good
    Expect 'refuses a copycat certificate' 'not sent'
    Is 'sent nothing to it' ((Posts).Count -eq 0)
} finally {
    $servers | Stop-Process -Force -ErrorAction SilentlyContinue
    Remove-Item "Cert:\LocalMachine\Root\$($ca.Thumbprint)"
    Remove-Item $temp -Recurse -Force -ErrorAction SilentlyContinue
}
exit $script:bad
