# 代码审查与 SIT 验收报告

审查日期：2026-12-01（北京时间）。项目：examDemo2。本报告替代 2026-11-30 的旧结论，依据当前工作区修复后的代码及本轮真实执行结果。

## 1. 验收结论

现有签到、舞台、学生、平台与只读大屏链路，在本次隔离单实例环境中通过验收。发现的事务、并发、鉴权、消息可靠性与界面操作缺陷已修复并回归。测试通过范围不包含尚未实现的活动创建产品流程、真实手机摄像头、现场弱网容量或多实例部署。

| 检查 | 结果 | 证据 |
| --- | --- | --- |
| 后端单元/Web 安全与真实 MySQL 事务测试 | 32 项通过，0 失败/错误/跳过 | `backend/target/surefire-reports/TEST-*.xml` |
| HTTP、数据库、权限、并发、WebSocket SIT | 79 项通过，0 失败 | `backend/target/sit/results.json` |
| Chrome 浏览器页面、按钮与断线回退 | 36 项通过，0 失败 | `backend/target/sit/browser-results.json` |
| RabbitMQ 故障恢复、重投、隔离及快照读取 | 5 项通过，0 失败 | `backend/target/sit/resilience-results.json` |
| 后端构建 | `mvn ... package` 通过，生成可运行 JAR | `backend/target/lixu-ceremony-0.1.0.jar` |
| 前端检查与生产构建 | `vue-tsc -b && vite build` 通过 | `frontend/dist/` |

JUnit 的 32 项由 29 项普通测试及 3 项可选真实 MySQL IT 组成。Mockito 的动态代理提示是警告；本轮没有旧报告所述的 self-attach 错误。

## 2. 环境与数据边界

> 环境更新（2026-12-01）：以下为此前测试使用的历史环境。两个独立 SIT 容器现已备份并移除，当前复用原有 `examdemo2` 三容器，测试通过 `lixu_sit` 数据库和 `/sit` vhost 隔离。最新操作见 `tests/sit/README.md`；历史测试结论不代表整理后重新执行了全部 SIT。

- 历史测试中，MySQL 8.0、RabbitMQ 3.13 为独立容器：`examdemo2-sit-mysql`、`examdemo2-sit-rabbitmq`。
- 数据保存在 `E:\dockerData\testDemo2\sit-20261201`，数据库为 `lixu_sit`；随机测试密码仅保存在本地忽略目录及数据目录的 secrets 中。
- MySQL 端口 13307、RabbitMQ AMQP 15683 / 管理 API 15684，测试后端端口 18081。
- 验证了全新数据库执行 V1–V4 迁移；没有修改已应用的迁移文件，也没有改写日常业务数据库。
- API SIT 每轮建立独立活动；业务夹具的活动创建及过期/租约故障注入使用测试容器 SQL。参与者、账号、签到、队列及平台租户操作调用真实 API。
- RabbitMQ 停机演练仅停止并恢复测试 RabbitMQ。测试结束后停止测试进程和容器，保留数据与证据。

## 3. 已修复的问题、理由与依据

| 优先级 | 原问题与后果 | 修复与理由 | 代码/验证依据 |
| --- | --- | --- | --- |
| P0 | `CommandService` 捕获业务拒绝后直接提交，可能留下部分业务写入和 Outbox | 命令行先落库，业务使用保存点；拒绝时回滚业务、审计和 Outbox，再提交首次拒绝结果；基础设施异常回滚整个事务 | `common/CommandService.java`；真实 MySQL 注入“先改业务并写 Outbox，再拒绝”的 IT。修复前已复现失败，修复后通过 |
| P0 | 入队位置分配、并发叫号、完成/跳过互相竞争 | 所有事件命令先锁 event，再写子表，统一锁顺序；保留数据库唯一约束。以每活动串行命令换取现场状态确定性 | 20 次同人签到仅 1 成功；10 次叫号仅 1 成功；5 次完成仅 1 成功；10 人并发自动入队无重复位置 |
| P0 | WebSocket 可匿名订阅、跨租户订阅，客户端可尝试冒充服务端广播 | STOMP CONNECT 验 JWT；SUBSCRIBE 验租户、活动成员、主题白名单；禁止客户端 SEND；限制 Origin；大屏设备只订本活动 `stage.current` | `RealtimeAuthorization`、`WebSocketConfig`；匿名、学生、跨租户、通配符、客户端广播和设备队列订阅的拒绝测试 |
| P0 | 当前舞台快照公开，持有活动标识即可读取姓名等信息 | 改为活动角色或活动绑定 DISPLAY 凭证；管理员可生成 12 小时只读链接。凭证以 fragment 传递，读取后清除地址，并只存当前标签页 sessionStorage | `DisplayController`、`StageController`、`SecurityConfig`、`DisplayView.vue`；匿名 401、学生 403、设备写操作和跨活动读取拒绝 |
| P0 | Outbox 的 SENDING 进程中断后永远无人回收，代理未确认也可能标记成功 | 回收过期租约；持久消息使用稳定 message ID、publisher confirm 与 mandatory 路由确认；仅代理确认且未退回才标记 SENT | `OutboxPublisher`、`RabbitConfig`；实际过期租约恢复及 RabbitMQ 停机/重启演练 |
| P0 | 消息缺少真实消费链路，坏消息可能无限重投 | 增加持久队列、Inbox 去重与消费者；消费失败有限重试，死信进入 `lixu.realtime.dead` | `RealtimeConsumer`、`application.yml`；真实 Outbox→RabbitMQ→Inbox→STOMP；重复 ID 只保留一条 Inbox；坏消息隔离通过 |
| P1 | 活动路由接受编码，但授权、成员 SQL 仍使用原字符串，造成工作人员可登录却无法操作 | 编码先按当前租户解析为不可变 ID；权限、成员增删统一用解析后的 ID，避免跨租户同名编码串台 | `Authz`、`EventController`；工作人员编码路由、同名跨租户活动、授权/撤销回归 |
| P1 | 重扫过期只识别 Timestamp，MySQL 返回 LocalDateTime 时绕过；批准等操作不幂等 | 统一校验两种日期类型；重扫申请、批准、驳回和撤销接入命令事务及审计；新申请会清理过期开放许可；消费校验参与者、范围和基准轮次 | `ReentryConsumeService`、`RescanController`；过期、错人、错范围、撤销、拒绝及单次并发消费回归 |
| P1 | 释放 WAITING / ON_STAGE 记录时不转换状态，不满足 DB CHECK；CHECKIN 重扫可能错误触发第二次舞台入队 | 释放时转为 CANCELLED 并清空位置，DONE 保留历史；签到许可不授予第二次舞台入场，已有占位时不自动再入队 | `StageService`、`CheckinService`；候场重入、自动入队与签到重扫组合通过 |
| P1 | 移出队列未更新 participant 状态，跳过/恢复/移出缺少审计和 Outbox | 同事务更新队列和参与者、版本、审计、Outbox；成功审计关联 command_id | `StageService`、`AuditService`；状态一致、审计与 Outbox 关联检查 |
| P1 | 舞台“移出”错误调用仅适用于候场的接口；完成后提示读取已清空 current；跳过后缺少恢复入口 | 新增仅舞台员/管理员可执行的取消登台命令；弹窗确认绑定原队列项；完成前捕获参与者；增加已跳过列表及恢复入口；按钮按权限展示 | `/stage/{id}/cancel`、`/stage/skipped`、`StageView.vue`；真实浏览器逐按钮验证 |
| P1 | 大屏和调度端依赖推送，断线后状态可能永久过期；旧活动回调可能残留 | 连接恢复时拉快照，每 5 秒 HTTP 核对；大屏显示最后更新时间/断线；主题变化取消旧订阅并丢弃旧主题消息，重连使用最新 Token | `useRealtime.ts`、`StageView.vue`、`DisplayView.vue`；阻断 WS 后仍更新，完全离线提示、恢复同步、设备刷新通过 |
| P1 | 并发 refresh 可能多次轮换，日期强转可能 500；已停用账号持旧 JWT 仍能读业务 | refresh 事务锁行、兼容日期；HTTP 校验账号、角色及租户有效性；设备也校验活动与租户 | `AuthService`、`AuthFilter`、`AccountAccess`；5 次同 Cookie 刷新仅 1 成功，停用账号和删除租户后 JWT 失效 |
| P1 | 二维码补发缺乏幂等，网络重试可能连续换码；并发首次打印可能碰唯一键 | 补发接入命令事务并保存首次结果；首次签发锁参与者行，二维码查看保持原载荷。正常重印不改变纸质码 | `ParticipantController`、`QrService`；同 key 补发只换一次、8 次首次下载同一 PNG、原码重印不失效、显式补发后旧码失效 |
| P2 | 缺失静态文件走通用异常返回 500；CSV 字段可能被表格软件当公式执行；开场检查写死“设备在线” | 资源缺失正确返回 404；CSV 危险前缀加引号保护；开场设备项改为待现场核验；菜单按钮增加可访问名称 | `ApiExceptionHandler`、`ParticipantService`、`EventDetailView.vue`、`AppShell.vue`；导出、404、390px 菜单与浏览器无未处理异常 |

命令请求使用字段排序后的哈希，避免 Map 次序或 JVM 重启导致同一语义请求误判冲突。旧版本已经保存的非规范哈希无法由返回结果完整还原；上线切换时应让在途命令完成，避免跨版本重试沿用改变过请求结构的旧幂等键。

## 4. 已跑通的业务链路

1. 管理员、签到员、队列员、舞台员及平台管理员登录；跨角色/跨租户拒绝。
2. 参与者新增、查询、编辑、删除、导入、导出；有现场记录者禁止直接删除。
3. 学生单独发号、重复发号重放、批量跳过已有账号、本人二维码/状态、修改/重置密码、停用与启用。
4. 二维码签名查询、篡改拒绝、首次签发、重印、显式补发、补发网络重试。
5. 签到→入队→移位→跳过/恢复→叫号→完成/取消→受控重扫；已完成者不能直接再次入队。
6. 重扫申请、批准、拒绝、撤销、过期、错人/错范围及并发一次性消费。
7. 真实消息投递、只读大屏、学生/匿名/跨租户 WebSocket 拒绝、客户端伪造广播拒绝。
8. 舞台控制与大屏的 HTTP 后备、离线提示、恢复同步、配对设备刷新。
9. 平台租户建立、管理员发放、租户删除后旧身份拒绝；刷新、CSRF 与登出撤销。

## 5. 后续建议及依据（尚未作为已完成项）

| 顺序 | 建议 | 理由与代码依据 |
| --- | --- | --- |
| P1，生产发布前 | 独立生产配置：强制配置 JWT/QR/Vault 密钥，禁用演示播种，HTTPS Cookie 启用 Secure，验证应用最小 DB 权限 | `application.yml` 和 `PasswordVault` 仍有公开开发默认密钥；`DataSeeder` 空库会播种演示账号；`AuthController` Cookie 固定 `secure(false)`。本地 SIT 使用独立随机 DB/MQ 密码，但不能证明生产配置安全 |
| P1，账号安全 | 明确首次修改初始密码的服务端门禁、重置密码后现有 Access Token 的即时撤销，以及登录限速/失败锁定 | 当前 must_change_password 是页面提示，修改/重置会撤销 Refresh Token，但 Access Token 未与密码更新时间绑定；failed_attempts 被累加，仍应完善限流与锁定政策。不要把“首次提示”描述成服务端强制 |
| P1，产品实用性 | 补齐活动创建、编辑、开始/结束流程及结束后的写入规则 | 当前 `EventController` 有列表/详情/成员接口，没有创建活动 API；新增租户还不能通过界面完成活动建立。本轮使用隔离 SQL 建立测试活动，未把该夹具当成产品能力 |
| P1，运维与多实例 | 为 DEAD/DLQ 加告警、受控补发；上线多个应用节点前改造实时广播拓扑并演练；补设备撤销/现有 WS 会话吊销 | 现为单个共享 `lixu.realtime` 队列 + 进程内 SimpleBroker，多节点会竞争消费，无法保证每节点大屏都收到推送。已连接会话的即时吊销也不能只靠 CONNECT/SUBSCRIBE 校验；当前设备凭证有 12 小时到期限制 |
| P1，现场验收 | iOS Safari、常用安卓浏览器真机扫纸质码、摄像头切后台/旋转/权限拒绝、实际场馆网络演练 | Chrome 无头浏览器不能代表真实摄像头、反光和 Wi-Fi/蜂窝环境；目前已验证的是 HTTP/WS 故障回退及人工编号通道 |
| P2，容量与事件风暴 | 按活动合并高频统计/舞台通知、实际目标人数和写入 QPS 压测，再评估每活动串行锁的吞吐 | 目前按每条消息推送有限舞台预览，完整候场列表不广播；每条消息仍会生成快照。单机并发测试不能代替大型典礼峰值或多实例压测 |
| P2，可重复部署 | 提供符合忽略约定的脱敏配置样例、打包前端静态目录或配置明确 dist 路径 | 用户要求忽略 `.env*`，远端已删除 `.env.example`；`WebAppConfig` 默认使用相对 `../frontend/dist`。只复制 JAR 或从其他工作目录启动，可能缺少前端资源 |

MySQL 8 没有 PostgreSQL 式原生 RLS。本次使用后端统一鉴权、租户/活动条件、复合外键和唯一约束保障隔离，并用跨租户 SIT 验证；没有将这些机制表述为数据库原生 RLS。需要更强数据库层边界时，应另行评估每租户数据库或支持 RLS 的数据库方案。

## 6. 性能观察与实际限制

本轮本机 100 次快照请求、20 并发：p95=75 ms，p99=77 ms，全部成功。该结果只说明当前测试夹具和机器下的读取表现，不代表 5000 人现场、远程网络或写入容量 SLA。

SQLite/H2 未参与本轮真实事务验收；故障恢复使用真实 MySQL 和 RabbitMQ。SENT 的定义是代理确认接收，不是每台大屏展示成功；最终显示仍通过快照/版本与轮询核对。消费者 Inbox 防止重复处理，但 WS 属于可重建展示通道，不能当作业务事实存储。

## 7. 复跑与接口变更

完整命令见 [tests/sit/README.md](tests/sit/README.md)。新增脚本位于 `tests/sit/`，不放入用户要求忽略的 `/scripts/` 或 `/docs/`。

- 重扫申请/审批/撤销/拒绝以及 QR 补发现在需要 `Idempotency-Key`，前端调用已同步更新。
- 匿名 `/stage/current` 不再返回数据；管理员通过活动详情发放只读设备链接。
- 新增 `POST /events/{eventId}/display-token`、`POST /events/{eventId}/stage/{queueItemId}/cancel`、`GET /events/{eventId}/stage/skipped`。
- `/stage/{id}/dequeue` 仍仅移出候场者；舞台取消使用独立接口，不释放历史入场占位。
- V1–V4 迁移未改动；本次无新增迁移。代码与报告保留在本地工作区，未提交或推送。
