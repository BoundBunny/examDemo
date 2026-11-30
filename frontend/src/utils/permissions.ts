/* ============================================================
   前端权限矩阵：与后端角色门槛保持一致。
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

/** 每个 navKey 允许的活动内角色（TENANT_ADMIN 永远视为拥有全部活动权限）。 */
const EVENT_NAV_ROLES: Record<string, string[]> = {
  participants: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  checkin: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  stage: ['QUEUE_STAFF', 'STAGE_STAFF'],
  display: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  approvals: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  'qr-print': ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'],
  // 仅租户管理员可见（无活动内角色要求）
  events: [],
  'student-accounts': [],
  members: [],
  audit: [],
};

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
  const roles: string[] = [];
  const eid = eventId || eventState.selectedId;
  if (eid) {
    for (const m of authState.memberships) {
      if (m.eventId === eid) roles.push(m.roleCode);
    }
  }
  // 兜底：me 接口里没有该活动时，尝试用 events 列表里的 roleCode
  if (!roles.length && eid) {
    const ev = authState.events.find((e) => e.id === eid);
    if (ev?.roleCode) roles.push(ev.roleCode);
  }
  return roles;
}

/**
 * 当前用户是否可见某个菜单/页面。
 * eventId 可选；不传时使用当前选中活动。
 */
export function canAccessNav(key: string, eventId?: string): boolean {
  if (key === 'dashboard') return !isPlatformAdmin() && currentSysRole() !== 'STUDENT';
  if (PLATFORM_NAV_KEYS.includes(key as NavKey)) return isPlatformAdmin();

  // 以下全部是租户域页面；平台管理员/学生不可见
  if (isPlatformAdmin()) return false;
  if (currentSysRole() === 'STUDENT') return false;

  if (currentSysRole() === 'TENANT_ADMIN') return true; // 租户管理员拥有全部租户页面

  // 员工：按活动内角色
  const allowed = EVENT_NAV_ROLES[key];
  if (allowed === undefined) return false; // 未登记的活动页面（如 events）员工不可见
  if (!allowed.length) return false; // 仅租户管理员的页面
  const roles = myEventRoles(eventId);
  if (!roles.length) {
    // 没有任何活动成员关系：保守起见仍展示通用页由后端兜底，这里选择不展示
    return false;
  }
  return roles.some((r) => allowed.includes(r));
}
