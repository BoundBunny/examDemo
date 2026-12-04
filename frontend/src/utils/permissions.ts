/* ============================================================
   前端岗位页面策略：按工作范围收拢导航，操作权限由后端独立校验。
   角色来源：
   - 系统角色 sysRole: PLATFORM_ADMIN / TENANT_ADMIN / EVENT_STAFF / DISPLAY / STUDENT
   - 活动内角色 event_member.role_code: ENTRY_STAFF / QUEUE_STAFF / STAGE_STAFF / TENANT_ADMIN
   前端只决定“是否展示 / 是否允许进入”，真正的强校验在后端。
   ============================================================ */
import { authState } from '../stores/auth';
import { eventState } from '../stores/events';

export type NavKey =
  | 'dashboard'
  | 'events'
  | 'participants'
  | 'checkin'
  | 'stage'
  | 'stage-entry'
  | 'display'
  | 'approvals'
  | 'qr-print'
  | 'student-accounts'
  | 'members'
  | 'audit'
  // 平台域
  | 'platform-overview'
  | 'tenants'
  | 'platform-audit'
  | 'platform-accounts';

/** 岗位菜单只保留工作所需入口；读取接口权限可能比导航更宽。 */
const EVENT_NAV_ROLES: Partial<Record<NavKey, readonly string[]>> = {
  participants: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  checkin: ['ENTRY_STAFF'],
  stage: ['QUEUE_STAFF', 'STAGE_STAFF'],
  // 扫码入队与舞台叫号是不同权限，不能共用 stage 的路由门槛。
  'stage-entry': ['ENTRY_STAFF', 'QUEUE_STAFF'],
  display: ['STAGE_STAFF'],
};

const TENANT_NAV_KEYS: readonly NavKey[] = [
  'dashboard', 'events', 'participants', 'checkin', 'stage', 'stage-entry',
  'display', 'approvals', 'qr-print', 'student-accounts', 'members', 'audit',
];

/** 平台域 navKey（仅 PLATFORM_ADMIN）。 */
export const PLATFORM_NAV_KEYS: NavKey[] = ['platform-overview', 'tenants', 'platform-audit', 'platform-accounts'];

export function currentSysRole(): string {
  return authState.user?.sysRole || '';
}

export function isPlatformAdmin(): boolean {
  return currentSysRole() === 'PLATFORM_ADMIN';
}

/** 当前用户在某活动下的活动内角色集合（TENANT_ADMIN 返回特殊标记）。 */
export function myEventRoles(eventId?: string): string[] {
  if (currentSysRole() === 'TENANT_ADMIN') return ['TENANT_ADMIN'];
  if (currentSysRole() !== 'EVENT_STAFF') return [];
  const key = eventId || eventState.selectedId;
  const event = authState.events.find((item) => item.id === key || item.code === key);
  if (!event) return [];
  const roles = authState.memberships
    .filter((membership) => membership.eventId === event.id)
    .map((membership) => membership.roleCode);
  // /me 的完整成员关系优先；活动摘要仅兼容未返回成员关系的会话。
  if (!roles.length && event.roleCode) roles.push(event.roleCode);
  return [...new Set(roles)].filter((role) => ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'].includes(role));
}

export function currentRoleLabel(eventId?: string): string {
  const role = currentSysRole();
  if (role === 'PLATFORM_ADMIN') return '平台管理员';
  if (role === 'TENANT_ADMIN') return '院校管理员';
  if (role === 'STUDENT') return '学生';
  if (role === 'DISPLAY') return '大屏设备';
  const labels: Record<string, string> = {
    ENTRY_STAFF: '签到工作人员', QUEUE_STAFF: '队列工作人员', STAGE_STAFF: '舞台工作人员',
  };
  return myEventRoles(eventId).map((item) => labels[item]).join(' / ') || '未分配岗位';
}

/** 导航和路由共用岗位策略；后端仍独立校验每项操作。 */
export function canAccessNav(key: string, eventId?: string): boolean {
  const role = currentSysRole();
  if (PLATFORM_NAV_KEYS.includes(key as NavKey)) return role === 'PLATFORM_ADMIN';
  if (!TENANT_NAV_KEYS.includes(key as NavKey)) return false;
  if (role === 'TENANT_ADMIN') return true;
  if (role !== 'EVENT_STAFF') return false;
  // 无活动的工作人员仍可进入空状态看板，不开放业务入口。
  if (key === 'dashboard') return true;
  const allowed = EVENT_NAV_ROLES[key as NavKey];
  return !!allowed && myEventRoles(eventId).some((item) => allowed.includes(item));
}
