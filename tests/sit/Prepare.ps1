param([string]$DataRoot='E:\dockerData\testDemo2')
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$run=Join-Path $repo 'backend/target/sit'
$names=@(docker ps -a --format '{{.Names}}')
if($LASTEXITCODE -ne 0){throw 'Start Docker Desktop first.'}
foreach($required in @('examdemo2-mysql','examdemo2-redis','examdemo2-rabbitmq')) {
    if($names -notcontains $required){throw "Required existing container $required is missing. Container creation is disabled."}
}
docker start examdemo2-mysql examdemo2-redis examdemo2-rabbitmq | Out-Null
if($LASTEXITCODE -ne 0){throw 'Failed to start existing containers.'}
$ready=$false
for($attempt=0;$attempt -lt 60;$attempt++) {
    $services=@(docker inspect examdemo2-mysql examdemo2-rabbitmq | ConvertFrom-Json)
    if($LASTEXITCODE -ne 0){throw 'Unable to inspect service health.'}
    if(@($services | Where-Object { $_.State.Health.Status -ne 'healthy' }).Count -eq 0){$ready=$true;break}
    Start-Sleep -Milliseconds 500
}
if(-not $ready){throw 'Existing services are not healthy yet. Retry later.'}
function EnvValue($container,$key) {
    $line=$container.Config.Env | Where-Object { $_.StartsWith($key+'=') } | Select-Object -First 1
    if(-not $line){throw "Missing container environment key: $key"}
    return $line.Substring($key.Length+1)
}
$dbInfo=$services | Where-Object {$_.Name -eq '/examdemo2-mysql'}
$mqInfo=$services | Where-Object {$_.Name -eq '/examdemo2-rabbitmq'}
$config=@{
    dbPassword=(EnvValue $dbInfo 'MYSQL_ROOT_PASSWORD'); mqPassword=(EnvValue $mqInfo 'RABBITMQ_DEFAULT_PASS')
    mqUser=(EnvValue $mqInfo 'RABBITMQ_DEFAULT_USER');mqVhost='/sit';mysqlContainer='examdemo2-mysql';mqContainer='examdemo2-rabbitmq'
    dbPort=[int]$dbInfo.NetworkSettings.Ports.'3306/tcp'[0].HostPort
    mqPort=[int]$mqInfo.NetworkSettings.Ports.'5672/tcp'[0].HostPort
    mqManagementPort=[int]$mqInfo.NetworkSettings.Ports.'15672/tcp'[0].HostPort
    sharedContainers=$true;root=$DataRoot
}
# Isolate test data by database and vhost, while reusing the original containers.
docker exec examdemo2-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -e "CREATE DATABASE IF NOT EXISTS lixu_sit CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci"'
if($LASTEXITCODE -ne 0){throw 'Unable to prepare the separate SIT database.'}
docker exec examdemo2-rabbitmq rabbitmqctl add_vhost /sit | Out-Null
if($LASTEXITCODE -ne 0){throw 'Unable to prepare the SIT vhost.'}
docker exec examdemo2-rabbitmq rabbitmqctl set_permissions -p /sit $config.mqUser '.*' '.*' '.*' | Out-Null
if($LASTEXITCODE -ne 0){throw 'Unable to set SIT vhost permissions.'}
New-Item -ItemType Directory -Force -Path $run | Out-Null
$config | ConvertTo-Json | Set-Content -LiteralPath (Join-Path $run 'config.local.json') -Encoding UTF8
Write-Output 'Reused the three original containers. SIT uses database lixu_sit and vhost /sit. No containers were created.'
