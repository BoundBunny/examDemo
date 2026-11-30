import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router';
import { authState, bootstrapAuth, roleHome } from '../stores/auth';
import { eventState, syncEventList } from '../stores/events';

const routes: RouteRecordRaw[] = [
  { path: '/', redirect: '/dashboard' },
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
    path: '/dashboard',
    name: 'dashboard',
    component: () => import('../views/DashboardView.vue'),
    meta: { navKey: 'dashboard', title: '数据看板' },
  },
  {
    path: '/events',
    name: 'events',
    component: () => import('../views/EventsView.vue'),
    meta: { navKey: 'events', title: '活动管理' },
  },
  {
    path: '/events/:eventId',
    name: 'event-detail',
    component: () => import('../views/EventDetailView.vue'),
    meta: { navKey: 'events', title: '活动详情' },
  },
  {
    path: '/events/:eventId/participants',
    name: 'participants',
    component: () => import('../views/ParticipantsView.vue'),
    meta: { navKey: 'participants', title: '参与者名录' },
  },
  {
    path: '/events/:eventId/participants/:participantId',
    name: 'participant-detail',
    component: () => import('../views/ParticipantDetailView.vue'),
    meta: { navKey: 'participants', title: '参与者档案' },
  },
  {
    path: '/events/:eventId/qr-print',
    name: 'qr-print',
    component: () => import('../views/QrPrintView.vue'),
    meta: { navKey: 'qr-print', title: '二维码与补发' },
  },
  {
    path: '/events/:eventId/checkin',
    name: 'checkin',
    component: () => import('../views/CheckinView.vue'),
    meta: { navKey: 'checkin', title: '签到台' },
  },
  {
    path: '/events/:eventId/entry',
    name: 'entry',
    component: () => import('../views/EntryView.vue'),
    meta: { navKey: 'checkin', title: '签到（H5）', bare: true },
  },
  {
    path: '/events/:eventId/stage',
    name: 'stage',
    component: () => import('../views/StageView.vue'),
    meta: { navKey: 'stage', title: '舞台控制' },
  },
  {
    path: '/events/:eventId/stage-entry',
    name: 'stage-entry',
    component: () => import('../views/StageEntryView.vue'),
    meta: { navKey: 'stage', title: '舞台入队（H5）', bare: true },
  },
  {
    path: '/events/:eventId/display',
    name: 'display',
    component: () => import('../views/DisplayView.vue'),
    meta: { navKey: 'display', title: '现场大屏', bare: true, public: true },
  },
  {
    path: '/events/:eventId/approvals',
    name: 'approvals',
    component: () => import('../views/ApprovalsView.vue'),
    meta: { navKey: 'approvals', title: '重扫审批' },
  },
  {
    path: '/events/:eventId/members',
    name: 'members',
    component: () => import('../views/MembersView.vue'),
    meta: { navKey: 'members', title: '成员与权限' },
  },
  {
    path: '/events/:eventId/student-accounts',
    name: 'student-accounts',
    component: () => import('../views/StudentAccountsView.vue'),
    meta: { navKey: 'student-accounts', title: '学生账号' },
  },
  {
    path: '/events/:eventId/audit',
    name: 'audit',
    component: () => import('../views/AuditView.vue'),
    meta: { navKey: 'audit', title: '审计日志' },
  },
  {
    path: '/platform/tenants',
    name: 'tenants',
    component: () => import('../views/TenantsView.vue'),
    meta: { navKey: 'tenants', title: '租户管理', platformOnly: true },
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
  if (to.meta.public) {
    if ((to.name === 'login' || (to.name === 'student-login' && authState.user?.sysRole === 'STUDENT')) && loggedIn) {
      return roleHome(authState.user?.sysRole);
    }
    return true;
  }
  if (!loggedIn) {
    return { path: to.meta.student ? '/student/login' : '/login', query: { redirect: to.fullPath } };
  }
  const role = authState.user?.sysRole;
  if (role === 'PLATFORM_ADMIN' && !to.meta.platformOnly) return '/platform/tenants';
  if (role !== 'PLATFORM_ADMIN' && to.meta.platformOnly) return roleHome(role);
  if (role === 'STUDENT' && !to.meta.student) return '/student';
  if (to.meta.student && role !== 'STUDENT') return roleHome(role);

  // Keep the event list ready before a view resolves its readable :eventId key.
  if (authState.events.length) syncEventList(authState.events);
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
  return true;
});

router.afterEach((to) => {
  const t = (to.meta.title as string) || '礼序 LIXU';
  document.title = `${t} · 礼序 LIXU`;
});

export default router;
