# SIT 复跑指南（复用现有容器）

2026-12-01 起仅使用现有 `examdemo2` Compose 项目，不再创建独立 SIT 容器。

| 服务 | 已有容器 | 宿主机端口 |
| --- | --- | --- |
| MySQL | `examdemo2-mysql` | `3307` |
| Redis | `examdemo2-redis` | `6380` |
| RabbitMQ | `examdemo2-rabbitmq` | AMQP `5673`，管理台 `15673` |
| 日常后端 | Java 进程 | `8080` |
| SIT 后端 | 按需启动的独立 Java 进程 | `18081` |

## 隔离与数据

容器复用，业务数据不混用：日常数据库为 `.env` 指定的 `graduation_saas`，日常 RabbitMQ vhost 为 `/lixu`；SIT 使用独立数据库 `lixu_sit` 和 vhost `/sit`。持久化继续使用 `E:\dockerData\testDemo2` 的原有挂载。

`Prepare.ps1` 检查并启动已有三个容器，从实际容器配置读取连接信息，准备测试数据库和 vhost，将密码保存在被 Git 忽略的 `backend/target/sit/config.local.json`。容器缺失则报错，不创建或重建容器。不要上传该配置。

## 执行

需要 PowerShell、JDK 21、Maven、Node.js 22+、Docker Desktop；浏览器检查需要 Chrome，可通过 `SIT_CHROME` 指定浏览器路径。

```powershell
.\tests\sit\Prepare.ps1
Push-Location frontend
npm.cmd ci
npm.cmd run build
Pop-Location
Push-Location backend
mvn -q test
mvn -q -DskipTests package
mvn -q dependency:build-classpath '-Dmdep.outputFile=target/sit/classpath.txt'
Pop-Location
.\tests\sit\Start-Backend.ps1 -Port 18081
node tests/sit/run.mjs
node tests/sit/browser.mjs
```

按顺序执行；API SIT 为每次测试建立新的测试活动，浏览器测试使用最近一次 API SIT 活动。脚本会修改测试活动及测试学生账号，不能对日常后端执行。

额外执行真实 MySQL 事务测试：

```powershell
$c = Get-Content backend/target/sit/config.local.json -Raw | ConvertFrom-Json
$env:LIXU_SIT = 'true'
$env:MYSQL_DATABASE = 'lixu_sit'
$env:MYSQL_HOST_PORT = [string]$c.dbPort
$env:MYSQL_APP_USER = 'root'
$env:MYSQL_APP_PASSWORD = $c.dbPassword
Push-Location backend
mvn -q '-Dtest=*Test,CommandAtomicityIT' test
Pop-Location
```

测试进程的环境变量只用于 SIT；日常后端应使用原有 `.env` 配置。

## 故障注入限制

原 `resilience.mjs` 会停启 RabbitMQ 并注入坏消息；复用日常容器后已增加入口阻断，不得对共享 RabbitMQ 运行这些故障注入。历史报告保留，不代表整理后的环境已重新执行故障注入。

## 证据与停止

JUnit 位于 `backend/target/surefire-reports/`；API、浏览器及历史恢复测试报告位于 `backend/target/sit/`。

测试结束只停止经 PID、命令行和监听端口核对的 SIT Java 进程。不要停止、删除或重建共享的三个容器。

## 旧环境归档

此前两个重复的 `examdemo2-sit-*` 容器已移除。原测试目录 `E:\dockerData\testDemo2\sit-20261201` 保留；SQL 备份、旧配置和整理前后容器清单位于 `E:\dockerData\testDemo2\backups\container-cleanup-20261201`。原有日常容器 ID 和挂载目录保持不变。
