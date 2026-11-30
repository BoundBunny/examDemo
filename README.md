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
│  │  ├─ student/           学生账号发放、学生本人二维码与状态
│  │  └─ realtime/          Outbox、RabbitMQ、WebSocket/STOMP
│  └─ src/main/resources/db/migration/  # V1 基线 + V2 学生账号 + V3 账号生命周期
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

> **端口说明（只有一个项目）**
>
> - `5173`：Vue3 前端开发服务器，**日常访问入口**（支持热更新）。
> - `8080`：Spring Boot 后端 API，前端通过 Vite 代理访问；也可直接访问 `/api/health` 检查健康。
> - `5180` 不属于本仓库。它是早期遗留的独立 Node 演示程序，已停止并移出到 `E:\github\test\examDemo2-legacy-app-20261130`；本仓库只保留 Spring Boot + Vue3 这一套。
>
> 生产部署时执行 `npm run build`，把 `frontend/dist` 交给 Spring Boot 或 Nginx 静态托管，对外只需一个域名/端口。

### 4. 演示账号

| 账号 | 密码 | 角色 | 用途 |
| --- | --- | --- | --- |
| `platform` | `platform123` | 平台管理员 | 平台租户管理 |
| `admin` | `admin123` | 租户管理员 | 活动、名册、二维码、审批、审计 |
| `staff1` | `staff123` | 签到员 ENTRY_STAFF | H5 扫码签到 |
| `staff2` | `staff123` | 舞台员 STAGE_STAFF | 呼叫/完成/舞台状态 |
| `staff3` | `staff123` | 队列员 QUEUE_STAFF | 首次入队、移位、跳过恢复 |

演示活动：`2026 届毕业典礼`（24 位参与者，12 人已签到，1 人上台中，4 人等待）。
学生账号无需预置：在「参与者与名册」页点击「发放学生账号」，系统会为未发放者生成账号与一次性初始密码。

### 平台与账号管理链路

- **平台管理员**（`platform`）只负责平台级治理：新建租户、创建/查看租户管理员、查看平台审计；平台管理员不直接操作任何租户的现场签到/舞台业务。
- **租户管理员**（`admin`）负责本租户：活动与名册、二维码、成员与活动角色、学生账号发放与生命周期、审批与审计。
- **租户员工**由租户管理员在「成员与权限」中创建或从已有员工中选择，再授予本活动的 `ENTRY_STAFF` / `QUEUE_STAFF` / `STAGE_STAFF` 角色；每次只对当前活动生效，可单独移除。
- **学生账号**由租户管理员发放和管理；学生在 `/student/login` 使用院校编码 + 账号 + 初始密码登录，首次登录后必须修改密码。

## 已实现能力（P0）

- 登录与鉴权：Access Token + HttpOnly Refresh Token 轮换、CSRF 校验、BCrypt 密码。
- 多租户/活动授权：平台管理员、租户管理员、现场角色（签到/队列/舞台）分层校验。
- 参与者管理：新增、编辑、搜索、状态筛选、软删除、二维码 PNG 生成与补发。
- 名册批量导入 / 导出（P1-01）：CSV 粘贴预校验（OK / 文件内重复 / 库内重复 / 校验失败）→ 确认建档，支持 UTF-8 BOM CSV 导出（含学生账号列）。
- 平台租户治理：平台管理员创建租户与首位租户管理员（一次性密码）、查看租户管理员、查看平台审计。
- 成员与权限：租户管理员从已有员工中选择或新建工作人员账号，授予 ENTRY_STAFF / QUEUE_STAFF / STAGE_STAFF；DISPLAY 是设备凭证，不作为用户角色；TENANT_ADMIN 权限由租户归属隐式获得。
- 学生账号：租户管理员可在参与者名录为单个或全部未发账号的参与者批量发放学生账号；支持按角色查看学生账号、重置密码、启用/停用；初始密码仅在发放/重置结果中出现一次；学生首次登录必须修改密码；删除参与者会同步停用其学生账号。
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

当前包含 22 个后端单元与 Web 安全测试，覆盖基础加密/JWT，以及学生归属、后台访问拦截、二维码只读与日期类型兼容。

## 设计文档

- [00-项目概述](docs/00-项目概述.md)
- [01-系统框架设计](docs/01-系统框架设计文档.md)
- [02-数据库结构设计](docs/02-数据库结构设计文档.md)
- [03-安全与异步性分析及建议](docs/03-安全与异步性分析及建议.md)
- [04-设计评审与落地建议](docs/04-设计评审与落地建议.md)
- [05-按优先级开工计划与Docker数据目录](docs/05-按优先级开工计划与Docker数据目录.md)
- [06-运行监控备份与故障恢复](docs/06-运行监控备份与故障恢复.md)
- [07-P1验收与压测报告](docs/07-P1验收与压测报告.md)

## P1 进度

- **P1-01 名册批量导入 / 原码打印 / 出错纠正（首版已完成）**：导入预校验、确认建档、CSV 导出；原码打印沿用二维码视图。
- **P1-02 完整队列调整（首批已完成）**：skip / resume / dequeue / move 上移下移；两阶段正整数停车位交换 + queueVersion 递增 + 审计。
- **P1-03 手机摄像头扫码（代码完成，待真机验收）**：`CameraScanner.vue` 优先 `BarcodeDetector`、降级 `jsQR`，释放全部 tracks；签到/入队支持扫码与手输双通道。
- **P1-04 监控 / 备份 / 故障恢复（已完成并实测）**：`scripts/backup-mysql.ps1`、`restore-mysql.ps1`、`healthcheck.ps1` + `docs/06-运行监控备份与故障恢复.md`；隔离恢复演练 participants=24/checked_in=12。
- **P1-05 容量压测（已完成）**：`scripts/loadtest.mjs`（读路径）与 `scripts/loadtest-write.mjs`（写路径）；5000 人名册下 30 QPS×60s 读 p95≈16ms/p99≈20ms、500 次/分钟签到写入全部成功、同一参与者 20 并发仅 1 成功。详见 `docs/07-P1验收与压测报告.md`。

P1 后续可继续补：导入失败行修正重提、批量原码 PDF 打印、队列拖拽排序、真实设备扫码链路回归。


## 学生登录与管理员发号

学生端入口：`/student/login`，登录后进入 `/student`。学生账号由租户管理员发放，没有公开注册；学生仅可查看绑定活动中本人的二维码、签到及上台状态，不能修改资料、签到、入队或申请重扫。

管理员操作：**参与者名录 → 发放学生账号** 可一次性为所有未发放的参与者生成账号与初始密码，结果支持复制或下载 CSV，随名册一并发送；也可在单个参与者详情中单独发放。系统会展示学生登录地址、院校编码、账号及本次设置的初始密码，关闭后不再显示密码；数据库只保存密码哈希，不通过查询接口返回密码。重复发放不会重置已有密码。请通过受控渠道将信息交给本人。

- `POST /api/auth/student/login`：`{ "tenantCode": "院校编码", "username": "管理员发放的账号", "password": "管理员发放的密码" }`。
- `GET /api/student/events`：当前学生关联的活动及本人状态。
- `GET /api/student/events/{eventId}`：该活动中本人的资料与状态；未绑定的活动返回 404。
- `GET /api/student/events/{eventId}/qrcode.png`：只读返回本人的现有有效二维码，不会隐式发新码或补码。
- `GET/POST /api/events/{eventId}/participants/{participantId}/student-account`：仅租户管理员查询/发放；POST 需要 `Idempotency-Key`，请求为 `{ "username": "...", "password": "..." }`。
- `POST /api/events/{eventId}/participants/student-accounts/bulk`：仅租户管理员批量发放；请求 `{ "participantIds": [] }`（空数组表示全部未发放者），响应一次性返回账号与初始密码、已有账号数及跳过原因。
- `GET /api/events/{eventId}/student-accounts`：仅租户管理员查看学生账号列表（支持搜索与分页，不返回密码）。
- `POST /api/events/{eventId}/student-accounts/{participantId}/reset-password`：仅租户管理员重置学生密码；请求 `{ "password": "可选，留空自动生成" }`，响应一次性返回新密码。
- `POST /api/events/{eventId}/student-accounts/{participantId}/disable|enable`：仅租户管理员停用/启用学生账号。
- `POST /api/auth/change-password`：登录用户修改自己的密码；学生首次登录强制修改。
- `POST /api/platform/tenants`、`POST /api/platform/tenants/{tenantId}/admins`：仅平台管理员创建租户与租户管理员（响应一次性返回初始密码）。
- `GET /api/events/{eventId}/members/candidates`、`POST /api/events/{eventId}/members/staff`：租户管理员搜索已有员工或创建工作人员账号，再分配活动角色。

使用增量 Flyway `V2__student_accounts.sql`，新增 STUDENT 角色及学生账号—参与者绑定表，不改写已应用的 V1 或现有学生的签到/队列记录。后端启动会执行迁移；已运行的旧进程需要重新启动才加载新接口和角色。学生 JWT 不授予后台权限；后端从当前身份解析参与者绑定，忽略任何试图替换本人身份的客户端参数。二维码/状态响应 `Cache-Control: no-store`。

学生页面每 5 秒核对本人状态，可手动刷新二维码；没有事件、缺码、过期或网络错误时提示联系管理员，不以演示数据冒充成功。院校编码在学生登录时必填，防止不同院校同名账号混淆。

学生端验收：前端生产构建通过，22 项后端单元/Web 安全测试、40 项隔离 MySQL 的 HTTP 检查、11 项无头浏览器检查通过。现有 8080 服务未中断，需重启后端加载 V2 迁移和学生接口。该验收未修改现有业务数据库。
