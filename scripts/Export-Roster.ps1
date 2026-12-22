[CmdletBinding()]
param(
    [string]$Markdown,
    [switch]$ValidateOnly
)

$ErrorActionPreference = 'Stop'
$folder = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\run\event'))
if (!$Markdown) { $Markdown = Join-Path $folder '최종명단.md' }
$destination = Join-Path $folder 'roster.json'
$statuses = @{ '확정' = 'CONFIRMED'; '미정' = 'PENDING'; '불참' = 'ABSENT' }
$rows = [Collections.Generic.List[object]]::new()
$phones = @{}

function Convert-RosterDate([string]$value, [string]$column, [int]$lineNumber) {
    if (!$value) { return $null }
    $date = $value.TrimEnd('.').Replace('.', '-').Replace('/', '-')
    if ($column -eq '축일') { $date = '2000-' + $date }
    $parsed = [datetime]::MinValue
    if (![datetime]::TryParseExact($date, 'yyyy-M-d', [cultureinfo]::InvariantCulture,
            [Globalization.DateTimeStyles]::None, [ref]$parsed)) {
        throw "$lineNumber 행의 $column 형식을 확인해 주세요."
    }
    if ($column -eq '축일') { return $parsed.ToString('MM-dd') }
    return $parsed.ToString('yyyy-MM-dd')
}

# Only the roster table is used. Ignore the source notes and never print personal data.
$headers = $null
$lineNumber = 0
foreach ($line in (Get-Content -LiteralPath $Markdown -Encoding UTF8)) {
    $lineNumber++
    $text = $line.Trim()
    if (!$text.StartsWith('|')) {
        if ($headers) { break }
        continue
    }
    if (!$text.EndsWith('|')) { throw "$lineNumber 행의 표 끝에 | 표시가 필요합니다." }
    $cells = @($text.Substring(1, $text.Length - 2) -split '(?<!\\)\|' | ForEach-Object { $_.Trim() })
    if (!$headers) {
        if ($cells -notcontains '행사조' -or $cells -notcontains '이름') { continue }
        $headers = $cells
        foreach ($column in '행사조','구분','참석 상태','이름','역할','생년월일','축일','전화번호') {
            if ($headers -notcontains $column) { throw "명단 표에 $column 열이 없습니다." }
        }
        continue
    }
    if ($cells.Count -ne $headers.Count) { throw "$lineNumber 행의 열 개수를 확인해 주세요." }
    if ($cells[0] -match '^:?-+:?$') { continue }
    $row = @{}
    for ($i = 0; $i -lt $headers.Count; $i++) { $row[$headers[$i]] = $cells[$i] }

    $name = $row['이름']
    if (!$name -or $name.Length -gt 100) { throw "$lineNumber 행의 이름을 확인해 주세요." }
    $attendance = $statuses[$row['참석 상태']]
    if (!$attendance) { throw "$lineNumber 행의 참석 상태를 확인해 주세요." }
    $team = $null
    if ($row['행사조'] -match '^([1-4])조$') { $team = [int]$Matches[1] }
    elseif ($row['행사조'] -ne '미배정') { throw "$lineNumber 행의 행사조를 확인해 주세요." }
    if ($row['구분'] -notin '교류조','추가 참석자','추가 후보') { throw "$lineNumber 행의 구분을 확인해 주세요." }
    $exchange = $row['구분'] -eq '교류조'
    $leader = $row['역할'] -match '임시조장'
    if ($leader -and !($exchange -and $team)) { throw "$lineNumber 행의 임시조장 소속을 확인해 주세요." }
    $staff = $row['역할'] -match '스태프|스탭|(^|\W)S($|\W)' -or $row['스태프'] -in 'S','O','Y','예','TRUE','1'
    $phone = $row['전화번호'] -replace '[\s-]',''
    if ($phone) {
        if ($phone -notmatch '^[0-9]{11}$') { throw "$lineNumber 행의 전화번호는 숫자 11자리여야 합니다." }
        if ($phones.ContainsKey($phone)) { throw "$lineNumber 행과 $($phones[$phone]) 행의 전화번호가 중복됩니다." }
        $phones[$phone] = $lineNumber
    }
    $rows.Add([pscustomobject][ordered]@{
        name = $name
        teamNo = $team
        attendance = $attendance
        groupType = $(if ($exchange) { 'EXCHANGE' } else { 'ADDITIONAL' })
        exchangeTeamNo = $(if ($exchange) { $team } else { $null })
        actingLeader = $leader
        staff = $staff
        birthDate = Convert-RosterDate $row['생년월일'] '생년월일' $lineNumber
        feastDay = Convert-RosterDate $row['축일'] '축일' $lineNumber
        phone = $(if ($phone) { $phone } else { $null })
    })
}
if (!$rows.Count) { throw '참가자가 있는 행사조 명단 표를 확인해 주세요.' }
if (!$ValidateOnly) {
    $json = ConvertTo-Json -InputObject $rows.ToArray() -Depth 4
    [IO.Directory]::CreateDirectory($folder) | Out-Null
    [IO.File]::WriteAllText($destination, $json + [Environment]::NewLine, [Text.UTF8Encoding]::new($false))
    Write-Output 'run/event/roster.json을 만들었습니다. 이미 생성된 행사 DB는 변경되지 않습니다.'
}
foreach ($group in ($rows | Group-Object attendance)) { Write-Output "$($group.Name) $($group.Count)" }
$confirmed = @($rows | Where-Object attendance -eq 'CONFIRMED')
Write-Output "확정 중 전화번호 미입력 $(@($confirmed | Where-Object { !$_.phone }).Count)명 · 조 미배정 $(@($confirmed | Where-Object { !$_.teamNo }).Count)명"
