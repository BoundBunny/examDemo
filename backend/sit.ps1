param([string]$Base="http://127.0.0.1:8080/api", [int]$Round=1)
$ErrorActionPreference = "Stop"
$script:pass = 0; $script:fail = 0
$script:last = $null
function Chk($name, [scriptblock]$blk) {
  try { $script:last = & $blk; Write-Host ("  [PASS] {0}" -f $name); $script:pass++ }
  catch { Write-Host ("  [FAIL] {0} :: {1}" -f $name, $_.Exception.Message); $script:fail++; $script:last = $null }
  return $script:last
}
function Api($method,$path,$token,$body,$idem){
  if (-not $idem -and $method -in @("POST","PUT","DELETE")) { $idem = [guid]::NewGuid().ToString() }
  $h = @{}
  if($token){ $h["Authorization"] = "Bearer $token" }
  if($idem){ $h["Idempotency-Key"] = $idem }
  $p = @{ Uri="$Base$path"; Method=$method; Headers=$h; UseBasicParsing=$true; TimeoutSec=15 }
  if($body -ne $null){ $p["ContentType"]="application/json"; $p["Body"]=($body | ConvertTo-Json -Depth 10) }
  try { $r = Invoke-WebRequest @p; return ($r.Content | ConvertFrom-Json) }
  catch {
    $resp = $_.Exception.Response
    if($resp){
      $status = [int]$resp.StatusCode
      $txt = ''
      try {
        if($resp.Content -is [System.Net.Http.HttpContent]) { $txt = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult() }
        elseif($resp.GetResponseStream) { $sr=New-Object IO.StreamReader($resp.GetResponseStream()); $txt=$sr.ReadToEnd() }
      } catch { $txt = "$($_.Exception.Message)" }
      if(-not $txt){ $txt = $_.ErrorDetails.Message }
      throw "$status $txt"
    } else { throw $_.Exception.Message }
  }
}
function New-Idem { [guid]::NewGuid().ToString() }

Write-Host "===== SIT ROUND $Round ($(Get-Date -Format 'HH:mm:ss')) ====="
$EVENT = "22222222-2222-7000-8000-000000000001"

Chk "health" { $r = Invoke-WebRequest -Uri "$Base/health" -UseBasicParsing; $j=$r.Content|ConvertFrom-Json; if($j.db -ne 'up'){throw "db not up"}; "ok" } | Out-Null

$admin = Chk "login tenant admin" { (Api POST "/auth/login" $null @{username="admin";password="admin123";tenantCode="demo"}).data }
$entry = Chk "login entry staff1" { (Api POST "/auth/login" $null @{username="staff1";password="staff123";tenantCode="demo"}).data }
$stageS = Chk "login stage staff2" { (Api POST "/auth/login" $null @{username="staff2";password="staff123";tenantCode="demo"}).data }
$plat = Chk "login platform" { (Api POST "/auth/login" $null @{username="platform";password="platform123"}).data }
$AT = $admin.accessToken; $ET = $entry.accessToken; $ST = $stageS.accessToken; $PT = $plat.accessToken

Chk "me" { (Api GET "/auth/me" $AT).data } | Out-Null
Chk "me/events" { (Api GET "/me/events" $AT).data } | Out-Null
Chk "platform /me/events empty" { $r=(Api GET "/me/events" $PT).data; if($r.Count -ne 0){ throw "expected empty" }; "ok" } | Out-Null
Chk "platform forbid active-event (403)" { try { Api GET "/me/active-event" $PT; throw "should forbid" } catch { if("$_" -match '^403'){ "ok-403" } else { throw $_ } } } | Out-Null

$plist = Chk "participants list" { (Api GET "/events/$EVENT/participants?pageSize=50" $AT).data }
$unchecked = $plist.items | Where-Object { -not $_.checkedIn } | Select-Object -First 1
if(-not $unchecked){ throw "NO_UNCHECKED_PARTICIPANT: all checked in; cannot run checkin path" }
$pcode = $unchecked.code

Chk "scan/lookup by code ($pcode)" { (Api POST "/events/$EVENT/scan/lookup" $ET @{code=$pcode}).data } | Out-Null

$idem = New-Idem
Chk "checkin manual ($pcode)" { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$pcode;method="MANUAL"} $idem } | Out-Null
Chk "checkin idempotent replay" { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$pcode;method="MANUAL"} $idem } | Out-Null
Chk "checkin duplicate rejected (409)" { try { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$pcode;method="MANUAL"} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null

Chk "stage enqueue ($pcode)" { Api POST "/events/$EVENT/stage/queue" $ET @{code=$pcode} (New-Idem) } | Out-Null
# clear any pre-existing on-stage person so call-next can proceed
$pre = Chk "stage state (pre)" { (Api GET "/events/$EVENT/stage/state" $ST).data }
if($pre.current -and $pre.current.queueItemId){ Chk "stage complete pre-existing on-stage" { Api POST "/events/$EVENT/stage/$($pre.current.queueItemId)/complete" $ST $null (New-Idem) } | Out-Null } else { Write-Host "  (no pre-existing on-stage)" }
Chk "stage call-next" { Api POST "/events/$EVENT/stage/call-next" $ST $null (New-Idem) } | Out-Null
$state = Chk "stage state2" { (Api GET "/events/$EVENT/stage/state" $ST).data }
if($state.current -and $state.current.queueItemId){ Chk "stage complete" { Api POST "/events/$EVENT/stage/$($state.current.queueItemId)/complete" $ST $null (New-Idem) } | Out-Null } else { Write-Host "  (skip complete: no current)" }

$queue = Chk "stage queue" { (Api GET "/events/$EVENT/stage/queue" $ST).data }
if($queue.items.Count -ge 2){ Chk "stage move UP" { Api POST "/events/$EVENT/stage/$($queue.items[1].id)/move" $ST @{direction="UP"} (New-Idem) } | Out-Null } else { Write-Host "  (skip move: <2 waiting)" }

# ---------- STAGE_QUEUE reentry: DONE participant re-enqueues with approved requestId ----------
$doneId = $unchecked.id
Chk "stage: participant completed (stageRound>=1 & not waiting)" { $pp=((Api GET "/events/$EVENT/participants?pageSize=50" $AT).data).items | Where-Object { $_.id -eq $doneId } | Select-Object -First 1; if(-not $pp){ throw "participant missing" }; if($pp.stageRound -lt 1){ throw "stageRound<1" }; "ok" } | Out-Null
Chk "stage reentry: plain enqueue of DONE rejected (409)" { try { Api POST "/events/$EVENT/stage/queue" $ET @{code=$pcode} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null
$sr = Chk "stage reentry: create STAGE request" { (Api POST "/events/$EVENT/participants/$doneId/rescan-requests" $AT @{scope="STAGE_QUEUE";reason="SIT 重新上台"}).data }
$srid = $sr.id
Chk "stage reentry: approve request" { (Api POST "/events/$EVENT/rescan-requests/$srid/approve" $AT $null (New-Idem)).data } | Out-Null
Chk "stage reentry: enqueue with APPROVED requestId succeeds" { $r=(Api POST "/events/$EVENT/stage/queue" $ET @{code=$pcode;requestId=$srid} (New-Idem)).data; if(-not $r.reentry){ throw "expected reentry=true" }; if($r.participant.stageRound -ne 2){ throw "expected stageRound=2 got $($r.participant.stageRound)" }; "stageRound2" } | Out-Null
Chk "stage reentry: replay same requestId rejected (409 consumed)" { try { Api POST "/events/$EVENT/stage/queue" $ET @{code=$pcode;requestId=$srid} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null


# ---------- rescan consume (reentry) chain ----------
# pick a fresh unchecked participant distinct from $unchecked
$unchecked2 = $plist.items | Where-Object { (-not $_.checkedIn) -and $_.id -ne $unchecked.id } | Select-Object -First 1
if(-not $unchecked2){ Write-Host "  (skip rescan chain: no second unchecked participant)" }
else {
  $p2 = $unchecked2
  Chk "rescan: initial checkin ($($p2.code))" { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$p2.code;method="MANUAL"} (New-Idem) } | Out-Null
  Chk "rescan: duplicate still 409 without requestId" { try { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$p2.code;method="MANUAL"} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null

  $rr = Chk "rescan: create CHECKIN request" { (Api POST "/events/$EVENT/participants/$($p2.id)/rescan-requests" $AT @{scope="CHECKIN";reason="SIT 重扫测试"}).data }
  $rid = $rr.id
  Chk "rescan: checkin with PENDING requestId rejected (409)" { try { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$p2.code;method="MANUAL";requestId=$rid} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null
  Chk "rescan: approve request" { (Api POST "/events/$EVENT/rescan-requests/$rid/approve" $AT $null (New-Idem)).data } | Out-Null
  Chk "rescan: checkin with APPROVED requestId succeeds" { $r=(Api POST "/events/$EVENT/scan/checkin" $ET @{code=$p2.code;method="MANUAL";requestId=$rid} (New-Idem)).data; if(-not $r.reentry){ throw "expected reentry=true" }; if($r.participant.checkinRound -ne 2){ throw "expected checkinRound=2 got $($r.participant.checkinRound)" }; "round2" } | Out-Null
  Chk "rescan: replay same requestId rejected (409 consumed)" { try { Api POST "/events/$EVENT/scan/checkin" $ET @{code=$p2.code;method="MANUAL";requestId=$rid} (New-Idem); throw "should 409" } catch { if("$_" -match '^409'){ "ok-409" } else { throw $_ } } } | Out-Null
}

Chk "stats overview" { (Api GET "/events/$EVENT/stats/overview" $AT).data } | Out-Null
Chk "stats activity" { (Api GET "/events/$EVENT/stats/activity?limit=10" $AT).data } | Out-Null
Chk "audit list" { (Api GET "/events/$EVENT/audit?limit=10" $AT).data } | Out-Null
Chk "participants export csv" { $r = Invoke-WebRequest -Uri "$Base/events/$EVENT/participants/export" -Headers @{Authorization="Bearer $AT"} -UseBasicParsing; if($r.Content.Length -gt 0){ "csv[$($r.Content.Length)]" } else { throw "empty" } } | Out-Null
Chk "qrcode png ($pcode)" { $r = Invoke-WebRequest -Uri "$Base/events/$EVENT/participants/$($unchecked.id)/qrcode.png?size=200" -Headers @{Authorization="Bearer $AT"} -UseBasicParsing; if($r.RawContentLength -gt 100){ "png[$($r.RawContentLength)]" } else { throw "small" } } | Out-Null

Chk "platform tenants" { (Api GET "/platform/tenants" $PT).data } | Out-Null
Chk "platform overview" { (Api GET "/platform/overview" $PT).data } | Out-Null

Write-Host ("===== ROUND {0} RESULT: PASS={1} FAIL={2} =====" -f $Round, $script:pass, $script:fail)
if($script:fail -gt 0){ exit 1 } else { exit 0 }
