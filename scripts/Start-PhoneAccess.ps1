[CmdletBinding()]
param([ValidateRange(1,65535)][int]$Port = 8080)

$ErrorActionPreference = 'Stop'
$server = "http://127.0.0.1:$Port"
$client = New-Object Microsoft.PowerShell.Commands.WebRequestSession
$connector = Join-Path $env:LOCALAPPDATA 'TheStephensPlan\tools\cloudflared.exe'
if (!(Test-Path -LiteralPath $connector)) {
    $connector = (Get-Command cloudflared.exe -ErrorAction SilentlyContinue).Source
}
if (!$connector) {
    throw 'Cloudflare 연결 프로그램을 설치해 주세요. winget install --id Cloudflare.cloudflared -e'
}

function Open-OperatorSession([string]$Key) {
    $json = ConvertTo-Json -InputObject @{ key = $Key } -Compress
    Invoke-RestMethod -Uri "$server/api/operator/session" -Method Post -WebSession $client `
        -ContentType 'application/json; charset=utf-8' -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec 5
}

function Connect-Operator {
    if ($script:secret) {
        Open-OperatorSession ([Net.NetworkCredential]::new('', $script:secret).Password)
    } elseif ($env:STEPHENS_OPERATOR_KEY) {
        Open-OperatorSession $env:STEPHENS_OPERATOR_KEY
    } else {
        Open-OperatorSession 'rehearsal'
    }
}

function Set-PhoneAddress([string]$Url, [string]$OnlyIfCurrent) {
    for ($attempt = 0; $attempt -lt 3; $attempt++) {
        try {
            $state = Invoke-RestMethod -Uri "$server/api/admin/state" -WebSession $client -TimeoutSec 5
            if ($OnlyIfCurrent -and $state.joinUrl -ne $OnlyIfCurrent) { return }
            if ($state.joinUrl -eq $Url) { return }
            $headers = @{ 'X-Admin-Revision' = [string]$state.revision }
            $body = ConvertTo-Json -InputObject @{ url = $Url } -Compress
            $null = Invoke-RestMethod -Uri "$server/api/admin/join-url" -WebSession $client `
                -Method Put -Headers $headers -ContentType 'application/json' -Body $body -TimeoutSec 5
            return
        } catch {
            if ($attempt -eq 2) { throw }
            if ($_.Exception.Response.StatusCode -eq 401) { Connect-Operator }
            elseif ($_.Exception.Response.StatusCode -ne 409) { throw }
        }
    }
}

function Test-PhoneAddress([string]$Url) {
    try {
        $page = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 4 -MaximumRedirection 0
        return $page.StatusCode -eq 200 -and $page.Content.Contains('id="phone-login"')
    } catch {
        return $false
    }
}

$secret = $null
try {
    Connect-Operator
} catch {
    if ($_.Exception.Response.StatusCode -ne 401) {
        throw "행사 서버에 연결할 수 없습니다. IntelliJ 또는 실행용 BAT에서 리허설, 실전 테스트, 본행사 중 하나를 먼저 실행해 주세요. $server"
    }
    $secret = Read-Host '사회자 운영 키' -AsSecureString
    Connect-Operator
}

$guard = [Threading.Mutex]::new($false, "Local\StephensPhoneAccess-$Port")
$ownsGuard = $false
$published = $null
$tunnel = $null
try {
    try { $ownsGuard = $guard.WaitOne(0) }
    catch [Threading.AbandonedMutexException] { $ownsGuard = $true }
    if (!$ownsGuard) {
        $state = Invoke-RestMethod -Uri "$server/api/admin/state" -WebSession $client -TimeoutSec 5
        Write-Host "이미 휴대폰 접속 창이 열려 있습니다. $($state.joinUrl)"
        Read-Host '닫으려면 Enter를 누르세요'
        return
    }
    Write-Host 'Cloudflare에 연결하는 중입니다. 휴대폰을 사용하는 동안 이 창을 열어 두세요.'
    $address = $null
    # Read both streams without blocking retries when the tunnel stops logging.
    $tunnel = [Diagnostics.Process]::new()
    $tunnel.StartInfo.FileName = $connector
    $tunnel.StartInfo.Arguments = "tunnel --no-autoupdate --url $server"
    $tunnel.StartInfo.UseShellExecute = $false
    $tunnel.StartInfo.RedirectStandardOutput = $true
    $tunnel.StartInfo.RedirectStandardError = $true
    $tunnel.StartInfo.WindowStyle = [Diagnostics.ProcessWindowStyle]::Hidden
    if (!$tunnel.Start()) { throw 'Cloudflare 연결 프로그램을 시작할 수 없습니다.' }
    $streams = foreach ($reader in @($tunnel.StandardOutput, $tunnel.StandardError)) {
        @{ reader = $reader; pending = $reader.ReadLineAsync() }
    }

    $nextSync = [datetime]::MinValue
    $probe = 0
    $nextProbe = [datetime]::MaxValue
    $retrying = $false
    while (!$tunnel.HasExited) {
        foreach ($stream in $streams) {
            while ($stream.pending -and $stream.pending.IsCompleted) {
                $line = $stream.pending.GetAwaiter().GetResult()
                if ($null -eq $line) { $stream.pending = $null; break }
                $stream.pending = $stream.reader.ReadLineAsync()
                if ($line -match 'https://(?!api\.|www\.)[a-z0-9-]+\.trycloudflare\.com(?=[/\s|"]|$)') {
                    $candidate = $Matches[0] + '/play'
                    if ($candidate -ne $address) {
                        $address = $candidate
                        $nextSync = [datetime]::MinValue
                        $probe = 0
                        $nextProbe = [datetime]::UtcNow.AddSeconds(2)
                        Write-Host "새 휴대폰 주소  $address"
                    }
                }
                if ($line -match '\b(ERR|WRN)\b') { Write-Host $line }
            }
        }

        if ($address -and [datetime]::UtcNow -ge $nextSync) {
            try {
                if ($published -eq $address -and !$retrying) {
                    # Detect a server restart without overwriting a manual edit in a live session.
                    $null = Invoke-RestMethod -Uri "$server/api/display/state" -WebSession $client -TimeoutSec 3
                } else {
                    Set-PhoneAddress $address
                    $published = $address
                    Write-Host "참가자·사회자 QR 등록 완료  $address" -ForegroundColor Green
                }
                $retrying = $false
                $nextSync = [datetime]::UtcNow.AddSeconds(8)
            } catch {
                if (!$retrying) {
                    Write-Warning "서버 연결과 QR 등록을 다시 시도합니다. 운영 키가 바뀌었다면 이 창을 닫고 휴대폰접속.bat를 다시 실행하세요."
                }
                $retrying = $true
                $nextSync = [datetime]::UtcNow.AddSeconds(2)
            }
        }

        # The laptop's DNS can lag behind a phone's. Never gate the local QR on this probe.
        if ($address -and [datetime]::UtcNow -ge $nextProbe) {
            $probe++
            if (Test-PhoneAddress $address) {
                Write-Host "휴대폰 입장 링크 확인 완료  $address" -ForegroundColor Green
                $nextProbe = [datetime]::MaxValue
            } elseif ($probe -ge 3) {
                Write-Warning "노트북에서 외부 응답을 확인하지 못했습니다. 휴대폰에서 $address 를 열어 확인하세요."
                $nextProbe = [datetime]::MaxValue
            } else {
                $nextProbe = [datetime]::UtcNow.AddSeconds(4)
            }
        }
        Start-Sleep -Milliseconds 300
    }
    if ($tunnel.ExitCode -ne 0) { throw 'Cloudflare 연결이 종료됐습니다. 네트워크 연결을 확인하고 휴대폰접속.bat를 다시 실행하세요.' }
} finally {
    if ($tunnel) {
        if ($tunnel.StartTime -and !$tunnel.HasExited) { $tunnel.Kill() }
        $tunnel.Dispose()
    }
    if ($published) {
        try { Set-PhoneAddress '' $published } catch { Write-Warning '기존 입장 주소를 해제하지 못했습니다.' }
    }
    if ($ownsGuard) { $guard.ReleaseMutex() }
    $guard.Dispose()
}
