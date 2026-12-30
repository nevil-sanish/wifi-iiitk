# wifi-iiitk: keeps this PC signed in to the IIIT Kottayam Wi-Fi. No administrator rights needed.
# Idea and login steps credited to https://github.com/Sanjay-Sunil/wired
param([string]$Command = 'help')

$Domain = 'iiitkottayam.ac.in'
$SsidPrefix = 'IIITKottayam'
$Probe = if ($env:WIFI_IIITK_PROBE) { $env:WIFI_IIITK_PROBE } else { 'http://connectivitycheck.gstatic.com/generate_204' }
$Home_ = if ($env:WIFI_IIITK_HOME) { $env:WIFI_IIITK_HOME } else { Join-Path $env:LOCALAPPDATA 'wifi-iiitk' }
$LoginFile = Join-Path $Home_ 'login.xml'
$FailsFile = Join-Path $Home_ 'fails'
$KeepaliveFile = Join-Path $Home_ 'keepalive'
$PidFile = Join-Path $Home_ 'pid'
$LogFile = Join-Path $Home_ 'log.txt'
$RunKey = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Run'
$Curl = Join-Path $env:SystemRoot 'System32\curl.exe'
$MaxFails = 3
$PortalLink = 'https?://[^"''\s<>]+/fgtauth\?[0-9a-fA-F]+'
$KeepaliveLink = 'https?://[^"''\s<>]+/keepalive\?[0-9a-fA-F]+'

New-Item -ItemType Directory -Force $Home_ | Out-Null

function Write-Log($Text) {
    $lines = @(Get-Content $LogFile -ErrorAction SilentlyContinue | Select-Object -Last 199)
    $lines + "$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')  $Text" | Set-Content $LogFile -Encoding UTF8
}

# Runs curl, optionally feeding $Secret through stdin so it never shows up in the process list.
function Invoke-Curl([string[]]$Arguments, [string]$Secret) {
    $start = New-Object System.Diagnostics.ProcessStartInfo
    $start.FileName = $Curl
    # Windows cannot check certificate revocation until the login is done, so skip only that part.
    $all = @('-q', '-sS', '-i', '-m', '8', '--noproxy', '*', '--ssl-no-revoke') + $Arguments
    $start.Arguments = ($all | ForEach-Object { '"' + ($_ -replace '(\\*)"', '$1$1\"' -replace '(\\+)$', '$1$1') + '"' }) -join ' '
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardInput = $true
    $start.RedirectStandardOutput = $true
    $start.RedirectStandardError = $true
    # With a UTF-8 console, .NET puts an invisible marker (BOM) in front of stdin, which would end up in
    # the password. ASCII has no marker, and the real bytes are written directly below.
    $encoding = $null
    try { $encoding = [Console]::InputEncoding; [Console]::InputEncoding = [System.Text.Encoding]::ASCII } catch { }
    try { $process = [System.Diagnostics.Process]::Start($start) }
    finally { if ($encoding) { try { [Console]::InputEncoding = $encoding } catch { } } }
    $errors = $process.StandardError.ReadToEndAsync()
    if ($Secret) {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($Secret)
        $process.StandardInput.BaseStream.Write($bytes, 0, $bytes.Length)
        $process.StandardInput.BaseStream.Flush()
    }
    $process.StandardInput.Close()
    $text = $process.StandardOutput.ReadToEnd()
    $process.WaitForExit()
    $errors.Wait()
    [pscustomobject]@{ Code = $process.ExitCode; Text = $text; Unsafe = $process.ExitCode -in 51, 60 }
}

# Fetches a page only if it proves it belongs to the college. The login page is sometimes reached by
# IP address, so there curl checks the certificate against the college's name instead.
function Invoke-College([string]$Url, [string[]]$Arguments = @(), [string]$Secret) {
    $refused = [pscustomobject]@{ Code = -1; Text = ''; Unsafe = $true }
    if ($Url -notmatch '^https://([^/:]+)(?::([0-9]+))?(/.*)$') { return $refused }
    $name = $Matches[1]; $port = if ($Matches[2]) { $Matches[2] } else { '443' }; $path = $Matches[3]
    if ($name.EndsWith(".$Domain")) { return Invoke-Curl (@($Url) + $Arguments) $Secret }
    if ($name -notmatch '^[0-9.]+$') { return $refused }
    $college = "portal.$Domain"
    Invoke-Curl (@("https://${college}:$port$path", '--connect-to', "${college}:${port}:${name}:$port") + $Arguments) $Secret
}

function Test-Online { (Invoke-Curl @($Probe)).Text -match '^HTTP/[0-9.]+ 204' }

function Get-Fails { if (Test-Path $FailsFile) { [int](Get-Content $FailsFile) } else { 0 } }

function Clear-Fails { Remove-Item $FailsFile -ErrorAction SilentlyContinue }

function Test-Campus {
    if ($env:WIFI_IIITK_ANY_NETWORK) { return $true }
    [bool](Get-NetConnectionProfile -ErrorAction SilentlyContinue | Where-Object { $_.Name -like "$SsidPrefix*" })
}

# Returns: online, signed-in, refused, paused, unsafe, no-login, other-portal or no-internet
function Invoke-SignIn {
    $page = Invoke-Curl @($Probe)
    if ($page.Code -ne 0) { return 'no-internet' }
    $link = [regex]::Match($page.Text, $PortalLink)
    if (-not $link.Success) {
        if ($page.Text -notmatch '^HTTP/[0-9.]+ 204') { return 'other-portal' }
        Clear-Fails
        # What the "keep this window open" page does in a browser.
        if (Test-Path $KeepaliveFile) { Invoke-College (Get-Content $KeepaliveFile) | Out-Null }
        return 'online'
    }
    Remove-Item $KeepaliveFile -ErrorAction SilentlyContinue
    if (-not (Test-Path $LoginFile)) { return 'no-login' }
    if ((Get-Fails) -ge $MaxFails) { return 'paused' }

    # http:// links only bounce to the https:// form, so follow a few.
    $url = $link.Value; $magic = $null
    foreach ($hop in 1..4) {
        $form = if ($url.StartsWith('http://')) { Invoke-Curl @($url) } else { Invoke-College $url }
        if ($form.Unsafe) { return 'unsafe' }
        if ($form.Code -ne 0) { return 'no-internet' }
        if ($form.Text -match 'name="magic"\s+value="([0-9a-fA-F]+)"') { $magic = $Matches[1]; break }
        $next = [regex]::Match($form.Text, $PortalLink)
        if (-not $next.Success) { return 'no-internet' }
        $url = $next.Value
    }
    if (-not $magic) { return 'no-internet' }

    $login = Import-Clixml $LoginFile
    $reply = Invoke-College ($url -replace '/fgtauth\?.*$', '/') @(
        '--data-urlencode', "4Tredir=$Probe", '--data-urlencode', "magic=$magic",
        '--data-urlencode', "username=$($login.UserName)", '--data-urlencode', 'password@-'
    ) $login.GetNetworkCredential().Password
    if ($reply.Unsafe) { return 'unsafe' }

    $keepalive = [regex]::Match($reply.Text, $KeepaliveLink)
    if ($keepalive.Success -or (Test-Online)) {
        if ($keepalive.Success) { Set-Content $KeepaliveFile $keepalive.Value }
        Clear-Fails
        return 'signed-in'
    }
    if ($reply.Code -ne 0) { return 'no-internet' }
    $fails = (Get-Fails) + 1
    Set-Content $FailsFile $fails
    if ($fails -ge $MaxFails) { 'paused' } else { 'refused' }
}

function Get-Message($Result) {
    switch ($Result) {
        'online' { 'Online.' }
        'signed-in' { 'Signed in.' }
        'refused' { "Login refused ($(Get-Fails) of $MaxFails). Wrong password, or signed in on too many devices." }
        'paused' { "Paused after $MaxFails refused logins. Run 'wifi-iiitk login' to fix your login, or 'wifi-iiitk check' to retry." }
        'unsafe' { 'The login page could not prove it belongs to the college. Your password was not sent.' }
        'no-login' { "No login saved. Run 'wifi-iiitk login'." }
        'other-portal' { 'This network has a different login page. Open it in a browser.' }
        default { 'Connected, but nothing is answering. Will keep trying.' }
    }
}

function Get-WifiState {  # changes whenever the PC joins, leaves or switches Wi-Fi
    ([System.Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces() |
        Where-Object { $_.NetworkInterfaceType -eq 'Wireless80211' -and $_.OperationalStatus -eq 'Up' } |
        ForEach-Object { $_.Id + ($_.GetIPProperties().UnicastAddresses.Address -join ',') }) -join ';'
}

function Start-Loop {
    $created = $false
    $mutex = New-Object System.Threading.Mutex($true, 'Local\wifi-iiitk', [ref]$created)
    if (-not $created) { return }
    Set-Content $PidFile $PID
    $last = $null; $wifi = $null; $next = Get-Date
    while ($true) {
        try {
            $now = Get-WifiState
            if ($now -ne $wifi -or (Get-Date) -ge $next) {
                if ($now -ne $wifi) { Start-Sleep 2; $now = Get-WifiState }
                $wifi = $now
                $next = (Get-Date).AddSeconds(60)
                if (Test-Campus) {
                    $result = Invoke-SignIn
                    if ($result -ne $last -or $result -eq 'signed-in') { Write-Log (Get-Message $result) }
                    $last = $result
                } else {
                    $last = $null
                    # A network can show up as "Identifying..." for a moment, so look again soon.
                    if ($wifi) { $next = (Get-Date).AddSeconds(10) }
                }
            }
        } catch { Write-Log "Problem: $($_.Exception.Message)" }
        Start-Sleep 5
    }
}

function Get-Loop {
    if (-not (Test-Path $PidFile)) { return }
    Get-Process -Id (Get-Content $PidFile) -ErrorAction SilentlyContinue | Where-Object { $_.ProcessName -eq 'powershell' }
}

function Enable-Auto {
    $script = Join-Path $Home_ 'wifi-iiitk.ps1'
    $arguments = "--headless powershell.exe -NoProfile -ExecutionPolicy Bypass -File `"$script`" run"
    if (-not (Test-Path $RunKey)) { New-Item $RunKey -Force | Out-Null }   # missing on fresh accounts
    Set-ItemProperty $RunKey 'wifi-iiitk' "conhost.exe $arguments"
    if (-not (Get-Loop)) { Start-Process conhost.exe $arguments -WindowStyle Hidden }
    'Automatic sign-in is on, and starts by itself when you log in to Windows.'
}

function Disable-Auto {
    Remove-ItemProperty $RunKey 'wifi-iiitk' -ErrorAction SilentlyContinue
    Get-Loop | Stop-Process -Force
    Remove-Item $PidFile -ErrorAction SilentlyContinue
    'Automatic sign-in is off.'
}

function Save-Login {
    $user = Read-Host 'College Wi-Fi username'
    $password = Read-Host 'Password (hidden)' -AsSecureString
    if (-not $user -or $password.Length -eq 0) { return 'Nothing saved.' }
    # Windows encrypts this so only your account on this PC can open it.
    New-Object System.Management.Automation.PSCredential($user, $password) | Export-Clixml $LoginFile
    Clear-Fails
    'Saved, encrypted for your Windows account.'
}

switch ($Command) {
    'run' { Start-Loop }
    'login' { Save-Login; if (Test-Campus) { Get-Message (Invoke-SignIn) } }
    'check' {
        Clear-Fails
        if (Test-Campus) { Get-Message (Invoke-SignIn) } else { 'Not on the campus Wi-Fi.' }
    }
    'status' {
        "Network:  $(if (Test-Campus) { 'campus Wi-Fi' } else { 'not on the campus Wi-Fi' })"
        "Internet: $(if (Test-Online) { 'working' } else { 'not working' })"
        "Login:    $(if (Test-Path $LoginFile) { 'saved' } else { "not saved (run 'wifi-iiitk login')" })"
        "Service:  $(if (Get-Loop) { 'active' } else { 'off' })"
        if (Get-Fails) { "Refused:  $(Get-Fails) of $MaxFails" }
    }
    'log' { Get-Content $LogFile -Tail 40 -ErrorAction SilentlyContinue }
    'on' { Enable-Auto }
    'off' { Disable-Auto }
    'forget' { Remove-Item $LoginFile -ErrorAction SilentlyContinue; 'Saved login deleted.' }
    'uninstall' {
        Disable-Auto
        $path = [Environment]::GetEnvironmentVariable('Path', 'User')
        [Environment]::SetEnvironmentVariable('Path', (($path -split ';' | Where-Object { $_ -and $_ -ne $Home_ }) -join ';'), 'User')
        'wifi-iiitk and your saved login are gone.'
        Remove-Item $Home_ -Recurse -Force
    }
    default {
@'
wifi-iiitk: stay signed in to the IIIT Kottayam Wi-Fi

  wifi-iiitk login      save or change your college login
  wifi-iiitk status     show what is going on
  wifi-iiitk check      sign in now
  wifi-iiitk log        recent activity
  wifi-iiitk on | off   start or stop automatic sign-in
  wifi-iiitk forget     delete the saved login
  wifi-iiitk uninstall  remove everything
'@
    }
}
