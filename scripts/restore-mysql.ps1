param(
  [Parameter(Mandatory = $true)][string]$BackupFile,
  [string]$Container = 'examdemo2-mysql',
  [string]$User = 'root',
  [string]$Password = $env:MYSQL_ROOT_PASSWORD,
  [string]$Database = 'graduation_saas'
)

$ErrorActionPreference = 'Stop'
if (-not $Password) { $Password = 'LixuRoot!2026' }
if (-not (Test-Path $BackupFile)) { throw "备份文件不存在：$BackupFile" }

$hash = (Get-FileHash -Algorithm SHA256 -Path $BackupFile).Hash
Write-Host "恢复 $BackupFile（SHA256=$hash）-> $Database"

# 恢复是破坏性操作：先建空库再导入；生产应先快照当前库
docker exec $Container mysql -u $User "-p$Password" -e `
  "DROP DATABASE IF EXISTS ``$Database``; CREATE DATABASE ``$Database`` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;"
if ($LASTEXITCODE -ne 0) { throw "创建数据库失败" }

Get-Content -Raw -Path $BackupFile |
  docker exec -i $Container mysql -u $User "-p$Password" --default-character-set=utf8mb4 $Database
if ($LASTEXITCODE -ne 0) { throw "导入失败，退出码 $LASTEXITCODE" }

docker exec $Container mysql -u $User "-p$Password" -N -e `
  "SELECT CONCAT('tables=', COUNT(*)) FROM information_schema.tables WHERE table_schema='$Database';"
Write-Host "恢复完成。请启动/重启后端执行 Flyway 校验并做登录与扫码冒烟。"
