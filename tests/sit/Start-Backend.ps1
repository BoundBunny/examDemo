param([int]$Port=18081)
$ErrorActionPreference='Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$backend = Join-Path $repo 'backend'
$configPath = Join-Path $backend 'target/sit/config.local.json'
if (!(Test-Path -LiteralPath $configPath)) { throw 'Prepare isolated dependencies using Prepare.ps1 first.' }
if (Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue) { throw "Port $Port is already in use; choose another SIT port." }
$config=Get-Content -LiteralPath $configPath -Raw | ConvertFrom-Json
if(-not $config.sharedContainers){throw 'Legacy duplicate-container configuration is retired. Run Prepare.ps1 to reuse the original containers.'}
$env:MYSQL_HOST_PORT=[string]$config.dbPort
$env:MYSQL_DATABASE='lixu_sit'
$env:MYSQL_APP_USER='root'
$env:MYSQL_APP_PASSWORD=$config.dbPassword
$env:MYSQL_MIGRATOR_USER='root'
$env:MYSQL_MIGRATOR_PASSWORD=$config.dbPassword
$env:RABBITMQ_HOST_PORT=[string]$config.mqPort
$env:RABBITMQ_USER=$config.mqUser
$env:RABBITMQ_PASSWORD=$config.mqPassword
$env:RABBITMQ_VHOST=$config.mqVhost
$env:SERVER_PORT=[string]$Port
$env:SERVER_ADDRESS='127.0.0.1'
$env:JWT_SECRET='isolated-sit-jwt-secret-with-more-than-32-bytes'
$env:QR_HMAC_SECRET='isolated-sit-qr-secret-with-more-than-32-bytes'
$env:CORS_ALLOWED_ORIGINS="http://127.0.0.1:$Port,http://127.0.0.1:5173,http://localhost:5173"
$classpath='target/classes;' + (Get-Content (Join-Path $backend 'target/sit/classpath.txt') -Raw).Trim()
$process=Start-Process -FilePath (Get-Command java).Source -ArgumentList @('-cp',$classpath,'com.lixu.ceremony.CeremonyApplication') -WorkingDirectory $backend -RedirectStandardOutput (Join-Path $backend "target/sit/backend-$Port.out.log") -RedirectStandardError (Join-Path $backend "target/sit/backend-$Port.err.log") -WindowStyle Hidden -PassThru
$process.Id | Set-Content (Join-Path $backend "target/sit/backend-$Port.pid")
for($attempt=0;$attempt -lt 50;$attempt++) {
    if ($process.HasExited) { throw "SIT backend exited; inspect backend/target/sit/backend-$Port.out.log" }
    try {
        $health=Invoke-RestMethod "http://127.0.0.1:$Port/api/health" -TimeoutSec 1
        if ($health.db -eq 'up') {
            # HTTP may be reachable before ApplicationRunner commits the demo fixture.
            $fixturesReady=docker exec $config.mysqlContainer sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B lixu_sit -e "SELECT COUNT(*) FROM tenant"' 2>$null
            if($LASTEXITCODE -eq 0 -and [int]$fixturesReady -gt 0){Write-Output "SIT backend ready on $Port, PID $($process.Id)"; return}
        }
    } catch {}
    Start-Sleep -Milliseconds 400
}
throw 'SIT backend did not become ready in time'
