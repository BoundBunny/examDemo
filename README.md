# 礼序 LIXU · 毕业典礼 QR 签到与舞台管理 SaaS

面向毕业典礼等大型颁授活动的 SaaS 多租户签到与舞台调度系统。平台以「租户（学校/院系）」隔离数据，每个租户可创建多场活动；活动当天，签到、队列与舞台工作人员使用手机浏览器扫码完成签到与上台调度，大屏实时展示当前上台者，管理端提供名册、二维码、审批、统计与审计。

本仓库按 `docs/05-按优先级开工计划与Docker数据目录.md` 实现：可运行的后端 API、Vue3 前端、MySQL 持久化、扫码签到、舞台队列、实时大屏、审批与审计的最小真实闭环（P0），并已落地 **P1-01 名册批量导入/ CSV 导出**、**P1-02 队列移位（move）**、**P1-03 摄像头扫码**、**P1-04 监控与备份恢复** 与 **P1-05 首轮压测**。

## 技术栈

- 前端：Vue 3 + TypeScript + Vite + Vue Router + Axios + STOMP.js
- 后端：Java 21 + Spring Boot 3.4（Web / Security / JDBC / AMQP / WebSocket）
- 数据库：MySQL 8.0（Flyway 管理 DDL 与种子数据）
- 消息：RabbitMQ 3.13（Outbox → RabbitMQ → STOMP 实时广播）
- 缓存：Redis 7.4（Compose 已启动，P0 暂未强依赖）
- 容器：Docker Compose，所有数据目录显式 bind mount 到 `E:/dockerData/testDemo2`

## 目录结构

```
examDemo2/
├─ backend/                 Spring Boot 后端
│  ├─ src/main/java/com/lixu/ceremony/
│  │  ├─ auth/              登录、JWT、会话、CSRF
│  │  ├─ common/            统一响应、异常、命令幂等、审计、TraceId
│  │  ├─ config/            Security、数据种子
│  │  ├─ event/             活动、成员、授权、重扫审批
│  │  ├─ participant/       参与者、二维码
│  │  ├─ checkin/           扫码查询与签到
│  │  ├─ stage/             舞台队列、呼叫、完成、跳过/恢复
│  │  ├─ stats/             看板、动态、审计
│  │  └─ realtime/          Outbox、RabbitMQ、WebSocket/STOMP
│  └─ src/main/resources/db/migration/V1__baseline.sql  # 17 张表
├─ frontend/                Vue3 + TS 前端（17 视图 / 18 路由）
├─ ui/                      高保真静态原型（设计参考）
├─ docs/                    00~05 设计文档
├─ compose.yaml             MySQL / Redis / RabbitMQ
└─ .env.example             环境变量模板
```

## 快速启动

### 1. 基础设施

```bash
cp .env.example .env        # Windows: copy .env.example .env
docker compose up -d
docker compose ps            # 三个容器应为 healthy / running
```

Docker 数据目录（首次启动自动创建）：`E:/dockerData/testDemo2/{mysql,redis,rabbitmq,uploads,exports,logs,secrets,backups}`。
MySQL 端口 `3307`、Redis `6380`、RabbitMQ `5673`（管理台 `15673`），详见 `.env`。

### 2. 后端

```bash
cd backend
mvn -q -DskipTests package
java -jar target/lixu-ceremony-0.1.0.jar
```

启动后 Flyway 自动建表并写入演示数据；服务监听 `http://127.0.0.1:8080`。
健康检查：`GET /api/health` → `{"status":"ok","service":"lixu-ceremony"}`。

### 3. 前端

```bash
cd frontend
npm install
npm run dev
```

打开 `http://127.0.0.1:5173`。Vite 已将 `/api` 与 `/ws` 代理到 `127.0.0.1:8080`。

### 4. 演示账号

| 账号 | 密码 | 角色 | 用途 |
| --- | --- | --- | --- |
| `platform` | `platform123` | 平台管理员 | 平台租户管理 |
| `admin` | `admin123` | 租户管理员 | 活动、名册、二维码、审批、审计 |
| `staff1` | `staff123` | 签到员 ENTRY_STAFF | H5 扫码签到 |
| `staff2` | `staff123` | 舞台员 STAGE_STAFF | 呼叫/完成/舞台状态 |
| `staff3` | `staff123` | 队列员 QUEUE_STAFF | 首次入队、移位、跳过恢复 |

演示活动：`2026 届毕业典礼`（24 位参与者，12 人已签到，1 人上台中，4 人等待）。

## 已实现能力（P0）

- 登录与鉴权：Access Token + HttpOnly Refresh Token 轮换、CSRF 校验、BCrypt 密码。
- 多租户/活动授权：平台管理员、租户管理员、现场角色（签到/队列/舞台）分层校验。
- 参与者管理：新增、编辑、搜索、状态筛选、软删除、二维码 PNG 生成与补发。
- 名册批量导入 / 导出（P1-01）：CSV 粘贴预校验（OK / 文件内重复 / 库内重复 / 校验失败）→ 确认建档，支持 UTF-8 BOM CSV 导出。
- 扫码签到：二维码/手动编号查询、确认签到、防重复签到、记录操作人与时间。
- 舞台队列：首次入队、按服务端位置排队、呼叫下一位、完成、跳过/恢复、移出队列、队列上移/下移（P1-02 move，两阶段停车位交换、版本与审计）。
- 实时大屏：`stage.current` 完整快照，WebSocket/STOMP + 轮询核对；公开只读。
- 审批与审计：重扫申请（CHECKIN / STAGE_QUEUE）提交、批准、驳回、撤销；操作审计。
- 命令幂等：关键写接口要求 `Idempotency-Key`，同 key 同请求返回首次结果，冲突 409。
- 数据一致：单库事务 + 唯一约束 + Outbox；MySQL 为唯一事实来源。

## 关键约定

- 写命令：`Authorization: Bearer <accessToken>` + `Idempotency-Key: <UUID>`。
- 刷新令牌：`POST /api/auth/refresh`，需 Cookie `lixu_rt` 与请求头 `X-CSRF-Token`。
- API 统一响应：成功 `{"data": ...}`；错误 `{"error":{"code","message","details"},"traceId","timestamp"}`。
- 时间统一 UTC，API 输出 ISO-8601（`Z`）。
- 二维码内容为签名令牌，数据库仅存 `token_hash` 与可重建载荷；重印不改变签到状态。

## 测试

```bash
cd backend
mvn test
```

当前包含 7 个后端单元测试（UUIDv7、HMAC、SHA-256、常量时间比较、JWT 签发/解析/篡改/过期）。

## 设计文档

- [00-项目概述](docs/00-项目概述.md)
- [01-系统框架设计](docs/01-系统框架设计文档.md)
- [02-数据库结构设计](docs/02-数据库结构设计文档.md)
- [03-安全与异步性分析及建议](docs/03-安全与异步性分析及建议.md)
- [04-设计评审与落地建议](docs/04-设计评审与落地建议.md)
- [05-按优先级开工计划与Docker数据目录](docs/05-按优先级开工计划与Docker数据目录.md)

## P1 进度

- **P1-01 名册批量导入 / 原码打印 / 出错纠正（首版已完成）**：导入预校验、确认建档、CSV 导出；原码打印沿用二维码视图。
- **P1-02 完整队列调整（首批已完成）**：skip / resume / dequeue / move 上移下移；两阶段正整数停车位交换 + queueVersion 递增 + 审计。
- **P1-03 手机摄像头扫码（代码完成，待真机验收）**：`CameraScanner.vue` 优先 `BarcodeDetector`、降级 `jsQR`，释放全部 tracks；签到/入队支持扫码与手输双通道。
- **P1-04 监控 / 备份 / 故障恢复（已完成并实测）**：`scripts/backup-mysql.ps1`、`restore-mysql.ps1`、`healthcheck.ps1` + `docs/06-运行监控备份与故障恢复.md`；隔离恢复演练 participants=24/checked_in=12。
- **P1-05 容量压测（首轮通过）**：`scripts/loadtest.mjs`，30 QPS×60s，p95≈9.7ms、p99≈14ms、错误率 0；5000 人数据集与写路径压测待补，详见 `docs/07-P1验收与压测报告.md`。

P1 后续可继续补：导入失败行修正重提、批量原码 PDF 打印、队列拖拽排序、真实设备扫码链路回归。
