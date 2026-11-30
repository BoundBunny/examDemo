# 礼序 LIXU · 毕业典礼签到与舞台管理前端

Vue 3 + TypeScript + Vite 单页应用，复用 `ui/` 静态原型的视觉语言（`src/styles/app.css`），并接入真实后端 API。

## 技术栈

- Vue 3（`<script setup lang="ts">`）+ Vue Router 4
- Axios（统一请求封装、401 自动刷新）
- @stomp/stompjs（WebSocket / STOMP 实时大屏）
- Vite 6 + vue-tsc

## 常用命令

```bash
cd frontend
npm install          # 安装依赖
npm run dev          # 本地开发，默认 http://localhost:5173
npm run build        # 生产构建（vue-tsc -b && vite build）
npm run preview      # 预览构建产物
npm run typecheck    # 仅类型检查（vue-tsc --noEmit）
```

开发服务器已将 `/api` 代理到 `http://127.0.0.1:8080`，`/ws` 代理到 `ws://127.0.0.1:8080`（见 `vite.config.ts`）。

## 演示账号

| 用户名 | 密码 | 角色 | 登录后首页 |
| --- | --- | --- | --- |
| `admin` | `admin123` | 运营管理员（TENANT_ADMIN） | `/dashboard` |
| `staff1` | `staff123` | 签到工作人员（ENTRY_STAFF） | `/dashboard` |
| `staff2` | `staff123` | 舞台工作人员（STAGE_STAFF） | `/dashboard` |
| `platform` | `platform123` | 平台管理员（PLATFORM_ADMIN） | `/platform/tenants` |

登录页提供上述账号的一键填充按钮。访问令牌存于 `localStorage`（`lixu_access_token`），刷新令牌为 HttpOnly Cookie（`lixu_refresh`），可读的 CSRF Cookie 为 `lixu_csrf`。

## 路由

| 路径 | 页面 | 视觉原型 |
| --- | --- | --- |
| `/login` | 登录 | `ui/login.html` |
| `/dashboard` | 数据看板 | `ui/dashboard.html` |
| `/events` | 活动管理 | `ui/events.html` |
| `/events/:eventId` | 活动详情 | `ui/event-detail.html` |
| `/events/:eventId/participants` | 参与者名录 | `ui/participants.html` |
| `/events/:eventId/participants/:participantId` | 参与者档案 | `ui/participant-detail.html` |
| `/events/:eventId/qr-print` | 二维码与补发 | `ui/qr-print.html` |
| `/events/:eventId/checkin` | 签到台（PC） | `ui/checkin.html` |
| `/events/:eventId/entry` | 签到（H5） | `ui/entry.html` |
| `/events/:eventId/stage` | 舞台控制 | `ui/stage.html` |
| `/events/:eventId/stage-entry` | 舞台入队（H5） | `ui/stage-entry.html` |
| `/events/:eventId/display` | 现场大屏 | `ui/display.html` |
| `/events/:eventId/approvals` | 重扫审批 | `ui/approvals.html` |
| `/events/:eventId/members` | 成员与权限 | `ui/members.html` |
| `/events/:eventId/audit` | 审计日志 | `ui/audit.html` |
| `/platform/tenants` | 租户管理 | `ui/tenants.html` |

## 目录结构

```
src/
  main.ts               # 应用入口
  App.vue               # 根组件（router-view + Toast）
  router/index.ts       # 路由与登录守卫
  api/
    client.ts           # axios 封装、令牌/CSRF、401 自动刷新、各资源 API
    types.ts            # 与后端契约对应的 TS 类型
  stores/
    auth.ts             # 轻量响应式认证 store
    events.ts           # 当前活动上下文 store
  composables/
    toast.ts            # 全局消息提示
    useRealtime.ts      # STOMP 实时订阅
  components/           # Icon / AppShell / Toast / Modal / StatCard / StatusPill / QrImage / ChartLine / ChartDonut
  styles/app.css        # 原型设计系统样式
  utils/format.ts       # 日期 / 百分比 / 头像等格式化
  views/                # 各页面视图
```

## 认证与请求约定

- 登录：`POST /api/auth/login`，返回 `data.accessToken / csrfToken / user`。
- 请求拦截器自动附加 `Authorization: Bearer <token>` 与 `X-CSRF-Token`（读取 `lixu_csrf` Cookie）。
- 响应拦截器遇到 401 时，单飞调用 `POST /api/auth/refresh`（带 `X-CSRF-Token`）并重放原请求；刷新失败跳转 `/login`。
- 幂等写入（签到、入队）自动携带 `Idempotency-Key: crypto.randomUUID()`。
- 所有 API 错误以其响应体 `{ error: { code, message } }` 或 `{ code, message }` 中的中文 `message` 通过 Toast 展示；常见业务码包括 `ALREADY_CHECKED_IN`、`INVALID_QR`、`ALREADY_QUEUED`、`ALREADY_DONE`、`NOT_CHECKED_IN`、`RESCAN_APPROVAL_REQUIRED`、`VERSION_CONFLICT` 等。

## 后端联调说明 / 假设

- 后端基址为同源 `/api`，WebSocket 为 `/ws`（STOMP）。大屏订阅主题：`/topic/tenant/{tenantId}/event/{eventId}/stage.current`。
- 大屏页（`/events/:eventId/display`）为公开路由：可用 `?token=<设备令牌>` 传入展示设备令牌；无令牌时回退使用登录令牌。后端未就绪时页面保持结构并显示「等待连接」。
- 若某接口后端尚未实现，页面会展示空状态或原型静态内容，不阻断其它功能；返回值均按 `{ data: ... }` 解包。
- 后端返回字段以 `src/api/types.ts` 中的契约为准；若实现有差异，请同步调整 `types.ts` 与对应 `api/client.ts`。

## Keynote 发布会风格（登录页 / 现场大屏）

登录页（`/login`、`/student/login`）与现场大屏（`/events/:eventId/display`）采用独立于暖米色后台的「纯黑发布会」视觉，定义在 `src/styles/keynote.css`，全部样式以 `.kn` 作用域前缀隔离，不影响其余页面。

设计规范（对应 `design.md`）：

- 纯黑舞台 `#000000`，唯一强调色电蓝 `#2997ff`（hover `#0071e3`），主文字 `#f5f5f7`，次级 `#86868b`，石墨卡片 `#1d1d1f`，边框 `rgba(255,255,255,.10)`。
- 字体 SF Pro Display（回退 -apple-system / Helvetica Neue / 系统字体）；大字号、负字距标题。
- 组件：玻璃导航（48px 高、黑 72% + 24px 模糊 + 底部 1px 白描边）、荧光胶囊按钮、深灰输入（聚焦转电蓝、无外环）、石墨规格卡（24px 圆角、32px 内距）。

滚动擦洗帧序列 `src/components/ScrubStage.vue`（登录页下方）：

- 外层 3.4×100vh，内层 `position: sticky` 100vh Canvas 覆盖层；在 `requestAnimationFrame` 中每帧只读一次 `scrollY`（不读 `getBoundingClientRect` 布局），DPR 封顶 2。
- 帧为 Canvas **程序化占位**（21×21 二维码网格随进度逐格点亮 + 电蓝扫光带 + 辉光），可后续替换为真实 WebP 帧序列（懒加载，绝不预载全部帧）。
- `prefers-reduced-motion` 时只绘制最终关键帧；关键文字（标题 / 副文）始终在 Canvas 之外的 DOM 层。
- 调试：URL 追加 `?scrub=<0~1>` 挂载后滚动到该进度；`?scrubprog=<0~1>` 直接渲染到该进度；`?noscrub=1` 关闭故事区（便于截图登录首屏）。

`frontend/shot-scroll.cjs` 为无头截图小工具（Node 22+ 全局 WebSocket 直连 Chrome DevTools Protocol）：`node shot-scroll.cjs <url> <scrollY> <out.png> [width] [height]`。
