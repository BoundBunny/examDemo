param(
  [string]$Container = 'examdemo2-mysql',
  [string]$User = 'root',
  [string]$Password = $env:MYSQL_ROOT_PASSWORD,
  [string]$Database = 'graduation_saas',
  [string]$OutDir = 'E:\dockerData\testDemo2\backups\mysql'
)

$ErrorActionPreference = 'Stop'
if (-not $Password) { $Password = 'LixuRoot!2026' }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$file = Join-Path $OutDir "$Database-$stamp.sql"

Write-Host "备份 $Database -> $file"
# --single-transaction 保证 InnoDB 一致性快照，不锁业务写入
docker exec $Container mysqldump -u $User "-p$Password" `
  --single-transaction --quick --routines --triggers `
  --set-gtid-purged=OFF --default-character-set=utf8mb4 $Database |
  Out-File -FilePath $file -Encoding utf8NoBOM
if ($LASTEXITCODE -ne 0) { throw "mysqldump 失败，退出码 $LASTEXITCODE" }

$hash = (Get-FileHash -Algorithm SHA256 -Path $file).Hash
$size = (Get-Item $file).Length
$meta = Join-Path $OutDir "$Database-$stamp.meta.txt"
@(
  "database=$Database"
  "createdAt=$((Get-Date).ToString('o'))"
  "file=$file"
  "bytes=$size"
  "sha256=$hash"
) | Set-Content -Path $meta -Encoding utf8

try {
  $binlog = docker exec $Container mysql -u $User "-p$Password" -e 'SHOW MASTER STATUS\G' 2>&1
  Add-Content -Path $meta -Value "binlog:`n$binlog" -Encoding utf8
} catch {
  Add-Content -Path $meta -Value 'binlog: unavailable' -Encoding utf8
}

Write-Host "完成：$size bytes，SHA256=$hash"
Write-Host "元数据：$meta"
