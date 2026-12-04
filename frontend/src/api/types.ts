/* ============================================================
   礼序 LIXU — API type definitions
   ============================================================ */

export type SysRole = 'PLATFORM_ADMIN' | 'TENANT_ADMIN' | 'STUDENT' | 'ENTRY_STAFF' | 'STAGE_STAFF' | 'DISPLAY' | string;

export interface StudentEvent {
  eventId: string;
  eventName: string;
  eventCode: string;
  venue: string | null;
  startsAt: string | null;
  endsAt: string | null;
  eventStatus: string;
  participantId: string;
  name: string;
  code: string;
  seatNo: string | null;
  college: string | null;
  program: string | null;
  checkedIn: boolean;
  checkedInAt: string | null;
  checkinRound: number;
  stageStatus: string;
  stageRound: number;
}

export interface StudentAccount {
  exists: boolean;
  userId?: string;
  username?: string;
  tenantCode?: string;
  status?: number;
  loginPath?: string;
}

export interface StudentCredential {
  participantId: string;
  code: string;
  name: string;
  username: string;
  password: string;
  tenantCode: string;
  loginPath: string;
}

export interface BulkStudentAccountResult {
  tenantCode: string;
  loginPath: string;
  created: number;
  skipped: number;
  alreadyIssued: number;
  accounts: StudentCredential[];
  skippedRows: Array<{ participantId: string; code: string; name: string; reason: string }>;
}

export interface User {
  id: string;
  username: string;
  displayName: string;
  sysRole: SysRole;
  tenantId?: string;
  tenantName?: string;
  mustChangePassword?: boolean;
}

export interface LoginResult {
  accessToken: string;
  expiresIn: number;
  csrfToken: string;
  user: User;
}

export interface Membership {
  eventId: string;
  eventName: string;
  roleCode: string;
}

export interface MeResult {
  user: User;
  memberships: Membership[];
  events: EventSummary[];
}

export interface EventStatsBrief {
  total: number;
  checkedIn: number;
}

export interface EventInput {
  code: string;
  name: string;
  venue?: string;
  startsAt?: string;
  endsAt?: string;
}

export interface EventSummary {
  id: string;
  code: string;
  name: string;
  status: string;
  venue: string;
  startsAt: string;
  endsAt: string;
  tenantId: string;
  roleCode: string;
  stats: EventStatsBrief;
}

export interface Tenant {
  id: string;
  code: string;
  name: string;
  plan: string;
  status: string;
  contactName: string;
  contactEmail: string;
  expiresAt: string;
  userCount: number;
  eventCount: number;
  adminUsername?: string | null;
  adminDisplayName?: string | null;
  adminStatus?: number | null;
}

export interface TenantInput {
  code: string;
  name: string;
  contactName?: string;
  contactEmail?: string;
  contactPhone?: string;
  plan?: string;
  expiresAt?: string | null;
}

export interface TenantAdmin {
  id: string;
  username: string;
  displayName: string;
  status: number;
  mustChangePassword?: boolean;
  password?: string | null;
  lastLoginAt?: string | null;
  createdAt?: string | null;
}

export interface TenantAdminResult {
  userId: string;
  tenantId: string;
  username: string;
  displayName: string;
  password: string;
  generatedPassword: boolean;
  mustChangePassword: boolean;
}

export interface PlatformAuditEntry {
  id: string;
  scopeKind: string;
  tenantId?: string | null;
  tenantName?: string | null;
  actorName: string;
  roleCode?: string;
  action: string;
  targetType?: string;
  outcome?: string;
  resultCode?: string;
  detail?: string;
  createdAt: string;
}

export interface PlatformOverview {
  tenants: number;
  activeTenants: number;
  events: number;
  users: number;
  participants: number;
  checkedIn: number;
  byTenant: PlatformTenantStat[];
}

export interface PlatformTenantStat {
  id: string;
  code: string;
  name: string;
  plan: string;
  status: string;
  eventCount: number;
  userCount: number;
  participantCount: number;
  checkedInCount: number;
}

export interface PlatformAccount {
  id: string;
  username: string;
  displayName: string;
  status: number;
  lastLoginAt?: string | null;
  createdAt?: string | null;
}

export interface PlatformAccountResult {
  userId: string;
  username: string;
  displayName: string;
  password: string;
  generatedPassword: boolean;
}

export interface StaffCandidate {
  userId: string;
  username: string;
  displayName: string;
  status: number;
  roles: string[];
}

export interface StaffCreateResult {
  userId: string;
  username: string;
  displayName: string;
  password: string;
  generatedPassword: boolean;
  roleCode: string;
  mustChangePassword: boolean;
}

export interface StudentAccountRow {
  participantId: string;
  code: string;
  name: string;
  userId: string;
  username: string;
  status: number;
  mustChangePassword: boolean;
  lastLoginAt?: string | null;
  issuedAt?: string | null;
}

export interface TrendPoint {
  hour: string;
  count: number;
}

export interface RecentActivity {
  action: string;
  actorName: string;
  participantName: string;
  createdAt: string;
  outcome: string;
}

export interface StatsOverview {
  total: number;
  checkedIn: number;
  notCheckedIn: number;
  waiting: number;
  onStage: number;
  done: number;
  checkinRate: number;
  trend: TrendPoint[];
  recent: RecentActivity[];
}

export type StageStatus = 'NOT_QUEUED' | 'WAITING' | 'ON_STAGE' | 'DONE' | 'SKIPPED' | string;

export interface Participant {
  id: string;
  code: string;
  name: string;
  email: string;
  seatNo: string;
  college: string;
  program: string;
  note: string;
  checkedIn: boolean;
  checkedInAt: string | null;
  checkedInByName: string | null;
  studentUsername?: string | null;
  studentAccountExists?: boolean;
  stageStatus: StageStatus;
  stageRound: number;
  checkinRound: number;
  createdAt: string;
}

export interface Paged<T> {
  items: T[];
  total: number;
  page: number;
  pageSize: number;
}

export interface QrInfo {
  tokenVersion: number;
}

export interface ImportRow {
  code?: string;
  name?: string;
  email?: string;
  seatNo?: string;
  college?: string;
  program?: string;
  note?: string;
  [key: string]: unknown;
}

export interface ImportPreviewRow {
  rowNo: number;
  code?: string;
  name?: string;
  status: 'OK' | 'DUPLICATE_IN_FILE' | 'DUPLICATE_DB' | 'INVALID' | string;
  message?: string;
  warning?: string;
  fields?: Record<string, string>;
}

export interface ImportPreviewResult {
  rows: ImportPreviewRow[];
  summary: { total: number; ok: number; warning: number; error: number };
}

export interface ImportCommitResult {
  created: number;
  skipped: number;
  errors: { rowNo: number; code?: string; message: string }[];
}

export interface ScanLookupResult {
  participant: Participant;
  qr: QrInfo;
}

export interface ScanCheckinResult {
  commandId: string;
  participant: Participant;
  checkedInAt: string;
  autoQueued: boolean;
}

export interface StageCurrent {
  queueItemId: string;
  participantId: string;
  name: string;
  code: string;
  college: string;
  program: string;
  photoUrl?: string | null;
  stageRound: number;
}

export interface StageQueueItem {
  queueItemId: string;
  participantId: string;
  name: string;
  code: string;
  college: string;
  program?: string;
  status: StageStatus;
  position?: number;
  joinedAt?: string;
  waitedSeconds?: number;
}

export interface StageState {
  tenantId: string;
  eventId: string;
  stateVersion: number;
  queueVersion: number;
  stageVersion: number;
  generatedAt: string;
  current: StageCurrent | null;
  preview: StageQueueItem[];
  waitingTotal: number;
  completedTotal: number;
  participantTotal: number;
}

export interface StageQueueResult {
  queueItemId: string;
  position: number;
  participant: Participant;
}

export type RescanScope = 'CHECKIN' | 'STAGE' | string;

export interface RescanRequest {
  id: string;
  participantId: string;
  participantName: string;
  scope: RescanScope;
  status: string;
  reason: string;
  baseCheckinRound: number;
  baseStageRound: number;
  expiresAt: string;
  createdAt: string;
  approvedAt?: string | null;
}

export interface AuditEntry {
  id: string;
  action: string;
  actorName: string;
  roleCode: string;
  participantName: string;
  targetType: string;
  outcome: string;
  resultCode: string;
  createdAt: string;
}

export interface Member {
  userId: string;
  displayName: string;
  username: string;
  roleCode: string;
  enabled: boolean;
  grantedAt: string;
}

export interface ApiErrorBody {
  error?: { code?: string; message?: string; details?: unknown };
  code?: string;
  message?: string;
}
