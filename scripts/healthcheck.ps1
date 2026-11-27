param(
  [string]$BaseUrl = 'http://127.0.0.1:8080',
  [int]$OutboxWarnSeconds = 60,
  [int]$OutboxCriticalSeconds = 300
)

$ErrorActionPreference = 'Stop'
try {
  $h = Invoke-RestMethod -Uri "$BaseUrl/api/health" -TimeoutSec 5
} catch {
  Write-Host "CRITICAL: /api/health 不可达：$($_.Exception.Message)"
  exit 2
}

$status = $h.status
$pending = 0
$oldest = 0
if ($h.outbox) {
  $pending = [int]$h.outbox.pending
  $oldest = [int]$h.outbox.oldestPendingSeconds
}

Write-Host ("status={0} db={1} outbox.pending={2} oldestPendingSeconds={3}" -f $status, $h.db, $pending, $oldest)

if ($status -ne 'ok' -or $h.db -ne 'up') {
  Write-Host 'CRITICAL: 服务或数据库不可用'
  exit 2
}
if ($oldest -ge $OutboxCriticalSeconds) {
  Write-Host "CRITICAL: Outbox 最老待发送 $oldest 秒，超过 $OutboxCriticalSeconds 秒"
  exit 2
}
if ($oldest -ge $OutboxWarnSeconds -or $pending -gt 1000) {
  Write-Host "WARN: Outbox 积压 pending=$pending oldest=$oldest"
  exit 1
}
Write-Host 'OK'
exit 0
