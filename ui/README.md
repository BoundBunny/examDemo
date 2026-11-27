# 礼序 LIXU · 毕业典礼签到与舞台管理系统 · UI 原型

面向多租户（平台 → 学校租户 → 活动 → 参与者）的一体化典礼运营平台高保真 UI。
纯静态 HTML/CSS/JS，无需构建、离线可运行。

## 如何查看

- 直接双击打开 `ui/index.html`（原型总览画廊，内嵌各页实时预览）。
- 或单独打开任意页面，例如 `ui/dashboard.html`。
- 所有页面共享 `ui/assets/app.css`（设计系统）与 `ui/assets/app.js`（侧边栏/顶栏/图标/图表/伪二维码渲染）。

## 页面清单（13 个）

| # | 文件 | 页面 | 角色 |
|---|------|------|------|
| 01 | `dashboard.html` | 运营看板：六项指标、签到趋势、舞台分布、候场队列、实时动态 | TENANT_ADMIN |
| 02 | `events.html` | 活动管理：活动封面卡、进度、全部活动表 | TENANT_ADMIN |
| 03 | `participants.html` | 参与者名录：名册导入预校验、批量建档、签到/舞台阶段 | TENANT_ADMIN |
| 04 | `checkin.html` | PC 签到台：扫码取景、身份核对、冲突处理 | ENTRY_STAFF |
| 05 | `entry.html` | 手机 H5 签到：扫码 → 核对 → 成功三屏流程 | ENTRY_STAFF |
| 06 | `stage.html` | 舞台控制台：当前登台、呼叫下一位、候场队列、节奏 | STAGE_STAFF |
| 07 | `display.html` | 现场大屏：当前授位姓名、公开编号、候场队列、实时时钟 | DISPLAY |
| 08 | `approvals.html` | 重扫审批：一次性许可、倒计时、状态流转 | TENANT_ADMIN |
| 09 | `qr-print.html` | 二维码打印：分区批量出码、原码重印、显式补发 | TENANT_ADMIN |
| 10 | `members.html` | 成员与权限：角色卡、成员表、权限矩阵 | TENANT_ADMIN |
| 11 | `audit.html` | 审计日志：按日时间线、操作概览、活跃操作人 | TENANT_ADMIN |
| 12 | `tenants.html` | 租户管理：生命周期、配额告警、方案分布、平台事件 | PLATFORM_ADMIN |
| 13 | `login.html` | 登录与角色：三角色切换、SSO、扫码登录 | 全部 |
| 14 | `stage-entry.html` | 手机舞台入队：扫码校验、防重复入队、入队成功/异常拦截 | STAGE_STAFF |
| 15 | `participant-detail.html` | 参与者详情：资料/邮箱/专属二维码/签到与上台状态/流转 | TENANT_ADMIN |

另有 `event-detail.html`（活动详情：开场检查、成员授权、设备配对、关键节点）。

## 设计语言

- **底色**：象牙暖底 `#F4EFE6` / 纸白 `#FBF8F2`
- **主色**：藏青 `#152A42`，香槟金 `#B28A4B` / `#C9A463`
- **语义色**：绿 `#4F7A5C`（成功）、琥珀 `#BE8A3B`（待处理）、红 `#B4574C`（冲突）
- **字体**：中文衬线标题（Noto Serif SC）、无衬线正文（Inter / Noto Sans SC）
- **组件**：卡片、KPI、状态胶囊、表格、时间线、进度条、环形图、折线图、手机外框、大屏

## 与业务规则的对应

- 签到唯一不可重复；重复触发 `ALREADY_CHECKED_IN`。
- 已入队（含 DONE/CANCELLED）不能自行再入队，需 `RESCAN_APPROVAL_REQUIRED` 一次性许可，默认 15 分钟有效。
- 每活动同一时刻仅一人 `ON_STAGE`，状态机 NONE → WAITING → ON_STAGE → DONE / CANCELLED。
- 看板区分「当前有效签到 / 当前轮次舞台状态 / 历史重扫次数」。
- 二维码只存 `token_hash`；重印只读、补发换码、重扫不换码。

## 功能要求符合性核对

| 功能要求 | 对应页面 | 状态 |
|---------|---------|------|
| 管理员登录 | `login.html`（运营管理员页签） | ✅ |
| 新增/编辑/查询参与者 | `participants.html`（手动建档 / 编辑 / 搜索） | ✅ |
| 资料含姓名、邮箱、唯一编号 | `participants.html` 表格列 + `participant-detail.html` | ✅ |
| 为每位参与者生成独立二维码 | `qr-print.html` 批量出码 + `participant-detail.html` 单人二维码 | ✅ |
| 查看签到状态与上台状态 | `participants.html` 两列 + `participant-detail.html` | ✅ |
| 搜索与状态筛选 | `participants.html` 搜索框 + 状态 chips | ✅ |
| 工作人员登录 | `login.html`（现场工作人员页签） | ✅ |
| 手机浏览器摄像头扫码、免安装 | `entry.html` 扫码取景（演示用取景框） | ✅ |
| 扫码显示资料并确认签到 | `entry.html` 第二屏「身份核对」 | ✅ |
| 记录签到时间及操作人员 | `entry.html` 成功页 + `participant-detail.html` | ✅ |
| 防止重复签到 | `entry.html` 第五屏「重复签到拦截」`ALREADY_CHECKED_IN` | ✅ |
| 无效二维码与异常处理 | `entry.html` 第六屏「无效二维码」`INVALID_QR` | ✅ |
| 手动输入编号 | `entry.html` 第四屏「手动输入编号」 | ✅ |
| 舞台扫描同一二维码 | `stage-entry.html` 扫码入队 | ✅ |
| 仅已签到可入队 | `stage-entry.html` 第二/第四屏 + `stage.html` 队列说明 | ✅ |
| 防止重复入队 | `stage-entry.html` `ALREADY_QUEUED` / `ALREADY_DONE` | ✅ |
| 按加入时间排候场队列 | `stage.html` 候场队列表（入队时间列） | ✅ |
| 呼叫下一位 | `stage.html`「呼叫下一位」 | ✅ |
| 确认完成上台 | `stage.html`「完成授位」 | ✅ |
| 全屏显示当前姓名+编号 | `display.html` | ✅ |
| 切换后自动更新 | `display.html` 标「大屏已同步 / 实时」（需后端 WebSocket） | ⚠️ 预留 |
| 六项统计 | `dashboard.html` 总登记 / 已签到 / 未签到 / 等候上台 / 正在上台 / 已完成上台 | ✅ |

> ⚠️ 自动更新为实时能力，静态原型仅做视觉占位；接后端时用 WebSocket/SSE 推送当前登台变更即可。

## 截图

`ui/shots/` 下含各页 1440px 桌面截图（大屏 1600×900、H5 多屏 1440×1750）。

## 备注

页面中的二维码、图表、图标均为前端即时生成的演示数据，不涉及真实后端接口。
