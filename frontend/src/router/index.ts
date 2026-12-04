import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router';
import { authState, bootstrapAuth, roleHome } from '../stores/auth';
import { eventState, syncEventList } from '../stores/events';
import { canAccessNav } from '../utils/permissions';

const routes: RouteRecordRaw[] = [
  {
    path: '/student/login',
    name: 'student-login',
    component: () => import('../views/LoginView.vue'),
    meta: { public: true, title: '学生登录' },
  },
  {
    path: '/student',
    name: 'student',
    component: () => import('../views/StudentView.vue'),
    meta: { student: true, title: '我的典礼' },
  },
  {
    path: '/login',
    name: 'login',
    component: () => import('../views/LoginView.vue'),
    meta: { public: true, title: '登录' },
  },
  {
    path: '/',
    name: 'home',
    component: () => import('../views/HomeRedirect.vue'),
    meta: { title: '首页' },
  },
  {
    path: '/dashboard',
    name: 'dashboard',
    component: () => import('../views/DashboardView.vue'),
    meta: { tenant: true, navKey: 'dashboard', title: '数据看板' },
  },
  {
    path: '/events',
    name: 'events',
    component: () => import('../views/EventsView.vue'),
    meta: { tenant: true, navKey: 'events', title: '活动管理' },
  },
  {
    path: '/events/:eventId',
    name: 'event-detail',
    component: () => import('../views/EventDetailView.vue'),
    meta: { tenant: true, navKey: 'events', title: '活动详情' },
  },
  {
    path: '/events/:eventId/participants',
    name: 'participants',
    component: () => import('../views/ParticipantsView.vue'),
    meta: { tenant: true, navKey: 'participants', title: '参与者名录' },
  },
  {
    path: '/events/:eventId/participants/:participantId',
    name: 'participant-detail',
    component: () => import('../views/ParticipantDetailView.vue'),
    meta: { tenant: true, navKey: 'participants', title: '参与者档案' },
  },
  {
    path: '/events/:eventId/qr-print',
    name: 'qr-print',
    component: () => import('../views/QrPrintView.vue'),
    meta: { tenant: true, navKey: 'qr-print', title: '二维码与补发' },
  },
  {
    path: '/events/:eventId/checkin',
    name: 'checkin',
    component: () => import('../views/CheckinView.vue'),
    meta: { tenant: true, navKey: 'checkin', title: '签到台' },
  },
  {
    path: '/events/:eventId/entry',
    name: 'entry',
    component: () => import('../views/EntryView.vue'),
    meta: { tenant: true, navKey: 'checkin', title: '签到（H5）', bare: true },
  },
  {
    path: '/events/:eventId/stage',
    name: 'stage',
    component: () => import('../views/StageView.vue'),
    meta: { tenant: true, navKey: 'stage', title: '舞台控制' },
  },
  {
    path: '/events/:eventId/stage-entry',
    name: 'stage-entry',
    component: () => import('../views/StageEntryView.vue'),
    meta: { tenant: true, navKey: 'stage-entry', title: '舞台入队（H5）', bare: true },
  },
  {
    path: '/events/:eventId/display',
    name: 'display',
    component: () => import('../views/DisplayView.vue'),
    meta: { tenant: true, navKey: 'display', title: '现场大屏', bare: true, public: true },
  },
  {
    path: '/events/:eventId/approvals',
    name: 'approvals',
    component: () => import('../views/ApprovalsView.vue'),
    meta: { tenant: true, navKey: 'approvals', title: '重扫审批' },
  },
  {
    path: '/events/:eventId/members',
    name: 'members',
    component: () => import('../views/MembersView.vue'),
    meta: { tenant: true, navKey: 'members', title: '成员与权限' },
  },
  {
    path: '/events/:eventId/student-accounts',
    name: 'student-accounts',
    component: () => import('../views/StudentAccountsView.vue'),
    meta: { tenant: true, navKey: 'student-accounts', title: '学生账号' },
  },
  {
    path: '/events/:eventId/audit',
    name: 'audit',
    component: () => import('../views/AuditView.vue'),
    meta: { tenant: true, navKey: 'audit', title: '审计日志' },
  },
  {
    path: '/platform/overview',
    name: 'platform-overview',
    component: () => import('../views/PlatformOverviewView.vue'),
    meta: { navKey: 'platform-overview', title: '运营看板', platformOnly: true },
  },
  {
    path: '/platform/tenants',
    name: 'tenants',
    component: () => import('../views/TenantsView.vue'),
    meta: { navKey: 'tenants', title: '租户管理', platformOnly: true },
  },
  {
    path: '/platform/audit',
    name: 'platform-audit',
    component: () => import('../views/PlatformAuditView.vue'),
    meta: { navKey: 'platform-audit', title: '平台审计', platformOnly: true },
  },
  {
    path: '/platform/accounts',
    name: 'platform-accounts',
    component: () => import('../views/PlatformAccountsView.vue'),
    meta: { navKey: 'platform-accounts', title: '平台账号', platformOnly: true },
  },
  {
    path: '/:pathMatch(.*)*',
    name: 'not-found',
    component: () => import('../views/NotFoundView.vue'),
    meta: { public: true },
  },
];

export const router = createRouter({
  history: createWebHistory(),
  routes,
  scrollBehavior: () => ({ top: 0 }),
});

router.beforeEach(async (to) => {
  if (!authState.ready) {
    await bootstrapAuth();
  }
  const loggedIn = !!authState.user;
  // 设备凭证仍可独立打开大屏；普通登录会话需要通过岗位路由校验。
  const displayEvent = authState.events.find((event) => event.id === to.params.eventId || event.code === to.params.eventId);
  const deviceDisplay = to.name === 'display' && (
    !!to.query.token || new URLSearchParams(to.hash.slice(1)).has('token') ||
    !!sessionStorage.getItem(`lixu_display_${to.params.eventId}`) ||
    (!!displayEvent && !!sessionStorage.getItem(`lixu_display_${displayEvent.id}`))
  );
  if (to.meta.public && (to.name !== 'display' || deviceDisplay)) {
    if ((to.name === 'login' || (to.name === 'student-login' && authState.user?.sysRole === 'STUDENT')) && loggedIn) {
      return roleHome(authState.user?.sysRole);
    }
    return true;
  }
  if (!loggedIn) {
    return { path: to.meta.student ? '/student/login' : '/login', query: { redirect: to.fullPath } };
  }
  const role = authState.user?.sysRole;

  // 学生只能进学生端
  if (role === 'STUDENT' && !to.meta.student) return '/student';
  if (to.meta.student && role !== 'STUDENT') return roleHome(role);

  // 平台域 / 租户域隔离
  if (role === 'PLATFORM_ADMIN' && !to.meta.platformOnly) return roleHome(role);
  if (role !== 'PLATFORM_ADMIN' && to.meta.platformOnly) return roleHome(role);

  // Keep the event list ready before a view resolves its readable :eventId key.
  syncEventList(authState.events);
  const rawEventKey = typeof to.params.eventId === 'string' ? to.params.eventId : '';
  if (rawEventKey) {
    const byId = eventState.list.find((item) => item.id === rawEventKey);
    if (byId?.code && byId.code !== rawEventKey) {
      return {
        path: to.path.replace(`/events/${rawEventKey}`, `/events/${byId.code}`),
        query: to.query,
        hash: to.hash,
        replace: true,
      };
    }
  }

  // 逐页权限校验：导航与路由共用岗位页面策略，操作由后端独立授权
  const navKey = to.meta.navKey as string | undefined;
  if (navKey) {
    const eventId = typeof to.params.eventId === 'string' ? resolveEventId(to.params.eventId) : undefined;
    if (!canAccessNav(navKey, eventId)) {
      return roleHome(role);
    }
  }
  return true;
});

function resolveEventId(keyOrId: string): string {
  const byId = eventState.list.find((e) => e.id === keyOrId);
  if (byId) return byId.id;
  const byCode = eventState.list.find((e) => e.code === keyOrId);
  return byCode?.id || keyOrId;
}

router.afterEach((to) => {
  const t = (to.meta.title as string) || 'signature pencil';
  document.title = `${t} · signature pencil`;
});

export default router;
