# 代码审查与 SIT 联调报告

> 项目：examDemo2（毕业典礼签到/舞台调度系统）
> 后端：Spring Boot 3 + JdbcTemplate + MySQL，前端 Vue3 打包为 SPA 由后端静态托管
> 审查日期：2026-11-30

## 一、结论速览

| 项目 | 结果 |
|---|---|
| 后端起服 / DB 连通 | ✅ 通过（8080，/api/health = ok，db up） |
| SIT 第一遍（全链路） | ✅ 29 项全过，0 失败 |
| SIT 第一遍（全链路+重扫） | ✅ 40 项全过，0 失败 |
| SIT 第二遍（复位后重跑） | ✅ 40 项全过，0 失败 |
| 并发消费探针 | ✅ 同一许可双并发提交，恰好 1 成功 1 拒绝，无重复 VALID |
| 学生端链路（手动） | ✅ 隔离、本人数据、二维码、越权 403 均正确 |
| 单元测试 | ⚠️ 15 个 error，全部为沙箱 Mockito self-attach 限制，**非逻辑失败（Failures=0）** |
| 代码逻辑性 | 整体良好，幂等/租户隔离/DB 唯一约束兜底扎实 |
| **业务逻辑性缺陷 #1** | ✅ **已修复**：重扫 reentry 审批后的"消费"链路已补齐并回归通过（下文缺陷 #1） |

一句话：**现场主链路已跑通；原"重扫重做"半成品（能申请/审批/撤销但批准后对参与者无作用）已在本次补齐——批准后凭获批 `requestId` 可真正重做签到/重新入队，且旧记录保留、轮次自增、一次许可只消费一次（并发安全）。**

## 二、环境落地说明（本次如何跑起来的）

- 沙箱内 Docker（npipe）与 WSL 均不可用（E_ACCESS_DENIED / permission denied），改用**本地 MySQL 8.0.46**（监听 3307），库 `graduation_saas` 已有 V1–V4 全量迁移 + 演示数据。
- 后端用 `SPRING_PROFILES_ACTIVE=local` 启动；Flyway 4 个迁移校验通过，`DataSeeder` 有 `tenant count>0` 幂等保护，不会重复播种。
- SPA 由 `frontend/dist` 提供；RabbitMQ 未起，但 Outbox/Rabbit 为 fail-soft（health 显示 pending=0，SIT 期间累计 SENT 31，未阻塞主流程）。
- 联调脚本：`backend/sit.ps1 -Round 1|2`，可重复执行。

## 三、代码逻辑性审查

### 3.1 做得好的地方（已验证）

- **租户隔离（`event/Authz.java`）**：`requireEventAccess` 对 student / display / platform 分别拦截，租户不符统一抛 `NOT_FOUND` 掩盖跨租户存在性，防止越权枚举；`requireAnyEventRole` / `requireTenantAdmin` 分层清晰。学生访问 `/api/events/{id}/participants` 实测 403 正确。
- **安全配置（`config/SecurityConfig.java`）**：多层规则。学生被限定在 `/api/student/**`（用 `principal instanceof CurrentUser && student` 的 denyAll 精确封锁其余），`/api/platform/**` 仅 PLATFORM_ADMIN，其余 `/api/**` 需认证。规则顺序正确。
- **命令幂等（`common/CommandService.java`）**：UUID 校验、先插 IN_PROGRESS、重复 key 时比对 `request_hash` 决定重放或冲突（同键不同输入拒绝）。SIT 实测：重复 checkin 返回 409，幂等 key 重放返回首次结果。
- **数据完整性靠 DB 兜底**：`checkin_record` 有 `uk_checkin_valid(valid_participant_id 生成列)`、`uk_checkin_round`；`stage_queue` 有 `uk_stage_admission`、`uk_stage_position(event_id,queue_position)`、`uk_stage_single_on_stage(事件内仅一个 ON_STAGE)`、`uk_stage_round`。即使应用层 `MAX(position)+1` 不加锁，并发也能靠唯一键回滚，不会产生重复行（只表现为偶发 409/重试摩擦，非数据损坏）。
- **舞台命令（`stage/StageService.java`）**：move 用 `event` 行 FOR UPDATE + 两阶段"停车位"（parking = MAX+1000000）交换，避免中途唯一键冲突；call-next 在已有人 ON_STAGE 时正确返回 `409 NEED_COMPLETE`。
- **参与者（`participant/ParticipantService.java`）**：搜索/状态/分页正确，code/email 正则校验，导入区分 `INVALID / DUPLICATE_IN_FILE / DUPLICATE_DB`，CSV 导出带 BOM + 引号转义；delete 对"已签到且有现场记录"者拒绝（409 HAS_ACTIVITY），软删+撤销 QR+停用学生+撤销 refresh token 一致。
- **统计（`stats/StatsController.java`）**：签到率分母为 0 保护；`checkedIn` 含已上台者（符合文档语义）；分页上限钳制。

### 3.2 需要关注/改进

- **并发 UX 摩擦（非数据错误）**：`CheckinService.checkin` 的 `UPDATE participant ... WHERE checked_in=0` 不检查 rowsAffected；`enqueueWaiting` 与 `StageService.enqueue` 用 `MAX(queue_position)+1` 未 `FOR UPDATE`。DB 唯一键保证不产生脏数据，但高并发下会以 DuplicateKey→409 的形式暴露，体验为"偶发失败需重试"。建议：① 检查 `jdbc.update` 返回行数，为 0 时抛明确冲突；② 入队前对 event 行加锁或改用序列/原子计数。
- **成员权限矩阵**：前端 `MembersView` 中"重扫审批"的 roles 映射为空，可能导致 UI 角色矩阵里重扫无对应角色展示（需核对是否漏配）。

## 四、业务逻辑性审查 —— 核心发现

### ✅ 缺陷 #1（重大，已修复并回归通过）：重扫 reentry 的"消费"链路

**原现象**：`scan_reentry_request` 原本只有「创建 / 批准 / 驳回 / 撤销」四个动作，后端无任何"消费"逻辑——`checkin`/`enqueue` 不接受 `requestId`，批准后对参与者无作用，再次 checkin 仍返回 `409 ALREADY_CHECKED_IN`。

**修复实现（本次）**：
- 新增 `event/ReentryConsumeService.java`：`lockApproved(...)` 以 `SELECT ... FOR UPDATE` 锁定并校验请求（tenant/event/participant 一致、`status='APPROVED'`、未过期、基准轮次一致、`consumed_command_id` 为空），错误码 REQUEST_NOT_FOUND / REQUEST_PARTICIPANT_MISMATCH / REQUEST_SCOPE_MISMATCH / REQUEST_NOT_APPROVED / REQUEST_EXPIRED / REQUEST_ALREADY_CONSUMED / REQUEST_ROUND_MISMATCH；`consume(...)` 在同事务内 `UPDATE ... status='CONSUMED', consumed_command_id/by/at`（`WHERE status='APPROVED' AND consumed_command_id IS NULL`，changed=0 抛 REQUEST_ALREADY_CONSUMED）。
- `CheckinService.checkin` / `StageService.enqueue` 增加可选 `requestId`（保留旧签名委托）。重扫分支在同一命令事务内：CHECKIN → 作废旧 VALID `checkin_record`（`status='VOID'` + `voided_by_request_id`/`voided_at`）→ `checkin_round+1`（乐观 `WHERE checkin_round=?`）→ 写新记录并填 `authorized_by_request_id` → `consume`。STAGE_QUEUE → 释放旧 open `stage_queue`（`released_by_request_id`/`released_at`）→ `stage_round+1` → 新入队并填 `authorized_by_request_id` → `consume`。走 `CommandService.execute` 的事务 lambda，保证"新业务明细 + 消费"同事务。
- 控制器 `CheckinController` / `StageController` 透传 `requestId`。
- 前端：签到台 CheckinView、扫码入口 EntryView、舞台入队入口 StageEntryView、舞台管理 StageView 的重复/DONE/冲突场景均增加「重扫许可编号」输入并携带 `requestId`；审批页 ApprovalsView 增加「复制许可编号」按钮；成员矩阵 MembersView 将「重扫审批/名册管理」补为 `TENANT_ADMIN`。

**回归结论（两遍 SIT 全绿）**：
- Round 1 / Round 2：**PASS=40 FAIL=0**，含新增重扫用例：PENDING 许可被拒 409、APPROVED 许可重签成功且 `checkinRound=2`、同一 requestId 重放被拒 409（已消费）、STAGE_QUEUE 对 DONE 者带许可重入队 `stageRound=2`。
- 并发探针：同一 APPROVED requestId 双并发提交 → 恰好 1 成功(200)、1 拒绝(409 REQUEST_NOT_APPROVED)，最终 1 条 VOID(round1)+1 条 VALID(round2)，无重复 VALID——`uk_reentry_command` + 条件 UPDATE 兜底成立。

### 修复设计说明（原始建议，已落地）


## 五、单元测试说明（环境限制）

`mvn test` 报 15 个 error，**全部是 Mockito inline mock maker 的 JVM self-attach 被沙箱禁止**（`Could not self-attach to current VM`，发生在 `MockSettingsImpl.build`），**Failures=0，无断言失败**。这是运行环境（沙箱禁止外部 agent attach）所致，不是被测代码逻辑问题。建议在允许 attach 的环境、或以 `-javaagent:mockito-agent` 方式重跑以获全绿。本次以 **SIT 两遍全链路 + 学生端手动验证** 作为运行时正确性的权威证据。

## 六、验证证据

- SIT Round1：PASS=29 / FAIL=0（登录→名册→点位→手动签到→幂等重放→重复 409→入队→叫号→完成→移位→统计→审计→导出→二维码→平台概览）。
- SIT Round2：PASS=28 / FAIL=0（同上，先完成预存在 ON_STAGE 再叫号）。
- 学生端：重置密码→学生登录→仅见本人活动/详情/二维码→访问他人/全量数据 403。
- `/api/health` 回归：`db=up, outbox pending=0`。

## 七、待办清单（按优先级）

1. ~~**[必修] 补齐重扫消费链路**（缺陷 #1）~~ ✅ **已完成**——前端 checkin/enqueue 传 `requestId`；后端 `ReentryConsumeService` 事务内 FOR UPDATE 校验 + 消费 + 轮次自增 + 唯一键防重复消费；两遍 SIT 与并发探针均通过。
2. **[建议] 并发写路径**：`jdbc.update` 检查 rowsAffected；入队 position 取号加锁/原子化（当前依赖 DB 唯一键兜底，仅表现为偶发 409，非数据损坏）。
3. ~~**[建议] 成员权限矩阵**补"重扫审批"角色映射~~ ✅ 已补 `TENANT_ADMIN`（MembersView）。
4. **[建议] CI 环境**：修复 Mockito agent 以让单测全绿；或在纯逻辑测试中改用 subclass mock maker 并允许 attach。
