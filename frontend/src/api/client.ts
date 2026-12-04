/* ============================================================
   礼序 LIXU — axios client + typed API wrappers
   - Bearer access token from auth store
   - 401 -> single-flight POST /auth/refresh (X-CSRF-Token from lixu_csrf cookie) then replay
   - error normalization to { code, message }
   ============================================================ */
import axios, {
  AxiosError,
  type AxiosInstance,
  type AxiosRequestConfig,
  type InternalAxiosRequestConfig,
} from 'axios';
import type {
  AuditEntry,
  EventSummary,
  EventInput,
  ImportCommitResult,
  ImportPreviewResult,
  ImportRow,
  LoginResult,
  MeResult,
  Member,
  Paged,
  Participant,
  RescanRequest,
  ScanCheckinResult,
  ScanLookupResult,
  StageQueueResult,
  StageState,
  StatsOverview,
  Tenant,
  TenantAdmin,
  TenantAdminResult,
  TenantInput,
  PlatformAuditEntry,
  PlatformOverview,
  PlatformAccount,
  PlatformAccountResult,
  StaffCandidate,
  StaffCreateResult,
  StudentAccountRow,
  StudentEvent,
  StudentAccount,
  BulkStudentAccountResult,
} from './types';

export const TOKEN_KEY = 'lixu_access_token';
export const CSRF_KEY = 'lixu_csrf';

/** Normalized API error used by the UI */
export class ApiError extends Error {
  code: string;
  status: number;
  details?: unknown;
  constructor(code: string, message: string, status: number, details?: unknown) {
    super(message);
    this.name = 'ApiError';
    this.code = code;
    this.status = status;
    this.details = details;
  }
}

/** allow the auth layer to register a "session expired" callback */
let onUnauthorized: (() => void) | null = null;
export function setUnauthorizedHandler(fn: () => void) {
  onUnauthorized = fn;
}

export function getCookie(name: string): string | null {
  const match = document.cookie.match(new RegExp('(?:^|; )' + name.replace(/([.*+?^${}()|[\]\\])/g, '\\$1') + '=([^;]*)'));
  return match ? decodeURIComponent(match[1]) : null;
}

let accessToken: string | null = null;
export function setAccessToken(token: string | null) {
  accessToken = token;
}
export function getAccessToken(): string | null {
  return accessToken;
}

export const http: AxiosInstance = axios.create({
  baseURL: '/api',
  withCredentials: true,
  timeout: 20000,
});

http.interceptors.request.use((cfg: InternalAxiosRequestConfig) => {
  if (accessToken) {
    cfg.headers.set('Authorization', `Bearer ${accessToken}`);
  }
  const csrf = getCookie(CSRF_KEY);
  if (csrf) cfg.headers.set('X-CSRF-Token', csrf);
  return cfg;
});

// ---- single-flight refresh ----
let refreshing: Promise<string | null> | null = null;

async function doRefresh(): Promise<string | null> {
  const csrf = getCookie(CSRF_KEY) || '';
  try {
    const res = await axios.post<{ data: { accessToken: string; expiresIn: number; csrfToken: string } }>(
      '/api/auth/refresh',
      {},
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf } },
    );
    const data = res.data?.data;
    if (data?.accessToken) {
      accessToken = data.accessToken;
      setAccessToken(data.accessToken);
      if (data.csrfToken) {
        document.cookie = `${CSRF_KEY}=${encodeURIComponent(data.csrfToken)}; path=/; SameSite=Lax`;
      }
      return data.accessToken;
    }
    return null;
  } catch {
    return null;
  }
}

http.interceptors.response.use(
  (res) => res,
  async (error: AxiosError) => {
    const cfg = error.config as (InternalAxiosRequestConfig & { _retried?: boolean }) | undefined;
    const status = error.response?.status ?? 0;

    if (status === 401 && cfg && !cfg._retried && !['/auth/refresh', '/auth/login', '/auth/student/login'].includes(String(cfg.url))) {
      cfg._retried = true;
      if (!refreshing) {
        refreshing = doRefresh().finally(() => {
          setTimeout(() => (refreshing = null), 0);
        });
      }
      const token = await refreshing;
      if (token) {
        cfg.headers.set('Authorization', `Bearer ${token}`);
        return http(cfg);
      }
      // refresh failed
      accessToken = null;
      setAccessToken(null);
      onUnauthorized?.();
    }

    throw normalizeError(error);
  },
);

function normalizeError(error: AxiosError): ApiError {
  const status = error.response?.status ?? 0;
  const body = error.response?.data as
    | { error?: { code?: string; message?: string; details?: unknown }; code?: string; message?: string }
    | undefined;
  const code = body?.error?.code || body?.code || `HTTP_${status}`;
  const message =
    body?.error?.message ||
    body?.message ||
    (status === 0 ? '网络连接失败，请检查后端服务是否可用' : `请求失败（${status}）`);
  const details = body?.error?.details;
  return new ApiError(code, message, status, details);
}

async function get<T>(url: string, params?: Record<string, unknown>): Promise<T> {
  const res = await http.get<{ data: T }>(url, { params });
  return res.data.data;
}
async function post<T>(url: string, body?: unknown, headers?: Record<string, string>): Promise<T> {
  const res = await http.post<{ data: T }>(url, body ?? {}, { headers });
  return res.data.data;
}
async function put<T>(url: string, body?: unknown): Promise<T> {
  const res = await http.put<{ data: T }>(url, body ?? {});
  return res.data.data;
}
async function del<T>(url: string): Promise<T> {
  const res = await http.delete<{ data: T }>(url);
  return res.data.data;
}

/* ----------------------------- auth ----------------------------- */
export const authApi = {
  login: (username: string, password: string, tenantCode?: string) => post<LoginResult>('/auth/login', { username, password, tenantCode }),
  studentLogin: (username: string, password: string, tenantCode: string) =>
    post<LoginResult>('/auth/student/login', { username, password, tenantCode }),
  logout: () => post<void>('/auth/logout'),
  me: () => get<MeResult>('/auth/me'),
  changePassword: (currentPassword: string | undefined, newPassword: string) =>
    post<{ ok: boolean }>('/auth/change-password', { currentPassword, newPassword }),
};

/* ----------------------------- me / events ----------------------------- */
export const meApi = {
  events: () => get<EventSummary[]>('/me/events'),
  activeEvent: () => get<EventSummary>('/me/active-event'),
};

export const studentApi = {
  events: () => get<StudentEvent[]>('/student/events'),
  event: (eventId: string) => get<StudentEvent>(`/student/events/${eventId}`),
  qrUrl: (eventId: string) => `/api/student/events/${eventId}/qrcode.png`,
};

export const studentAccountApi = {
  status: (eventId: string, participantId: string) =>
    get<StudentAccount>(`/events/${eventId}/participants/${participantId}/student-account`),
  issue: (eventId: string, participantId: string, body: { username: string; password: string }, key: string) =>
    post<StudentAccount>(`/events/${eventId}/participants/${participantId}/student-account`, body, { 'Idempotency-Key': key }),
  bulkIssue: (eventId: string, participantIds: string[] = []) =>
    post<BulkStudentAccountResult>(`/events/${eventId}/participants/student-accounts/bulk`, { participantIds }),
  list: (eventId: string, params: { search?: string; page?: number; pageSize?: number } = {}) =>
    get<Paged<StudentAccountRow>>(`/events/${eventId}/student-accounts`, {
      search: params.search || undefined,
      page: params.page ?? 1,
      pageSize: params.pageSize ?? 20,
    }),
  resetPassword: (eventId: string, participantId: string, password?: string) =>
    post<{ participantId: string; username: string; password: string; loginPath: string }>(
      `/events/${eventId}/student-accounts/${participantId}/reset-password`, { password }),
  disable: (eventId: string, participantId: string) =>
    post<{ participantId: string; status: number }>(`/events/${eventId}/student-accounts/${participantId}/disable`),
  enable: (eventId: string, participantId: string) =>
    post<{ participantId: string; status: number }>(`/events/${eventId}/student-accounts/${participantId}/enable`),
};

export const tenantApi = {
  list: () => get<Tenant[]>('/platform/tenants'),
  create: (body: TenantInput) => post<Tenant>('/platform/tenants', body),
  admins: (tenantId: string) => get<TenantAdmin[]>(`/platform/tenants/${tenantId}/admins`),
  createAdmin: (tenantId: string, body: { username?: string; displayName?: string; password?: string }) =>
    post<TenantAdminResult>(`/platform/tenants/${tenantId}/admins`, body),
  resetAdminPassword: (tenantId: string, userId: string) =>
    post<TenantAdminResult>(`/platform/tenants/${tenantId}/admins/${userId}/reset-password`, {}),
  remove: (tenantId: string) => del<{ tenantId: string; deleted: boolean; disabledUsers: number; archivedEvents: number }>(`/platform/tenants/${tenantId}`),
  audit: (limit = 100) => get<PlatformAuditEntry[]>('/platform/audit', { limit }),
};

/* ----------------------------- platform ----------------------------- */
export const platformApi = {
  overview: () => get<PlatformOverview>('/platform/overview'),
  accounts: () => get<PlatformAccount[]>('/platform/accounts'),
  createAccount: (body: { username?: string; displayName?: string; password?: string }) =>
    post<PlatformAccountResult>('/platform/accounts', body),
};

/* ----------------------------- events ----------------------------- */
export const eventApi = {
  create: (input: EventInput) => post<EventSummary>('/events', input),
  displayToken: (eventId: string) => post<{ displayPath: string; expiresIn: number }>(`/events/${eventId}/display-token`),
  get: (eventId: string) => get<EventSummary>(`/events/${eventId}`),
  overview: (eventId: string) => get<StatsOverview>(`/events/${eventId}/stats/overview`),
};

/* ----------------------------- participants ----------------------------- */
export interface ParticipantQuery {
  area?: string;
  search?: string;
  status?: string;
  page?: number;
  pageSize?: number;
}
export type ParticipantInput = Partial<
  Pick<Participant, 'name' | 'code' | 'email' | 'seatNo' | 'college' | 'program' | 'note'>
>;

export const participantApi = {
  list: (eventId: string, q: ParticipantQuery) =>
    get<Paged<Participant>>(`/events/${eventId}/participants`, {
      search: q.search || undefined,
      status: q.status || undefined,
      area: q.area === 'ALL' ? undefined : q.area,
      page: q.page ?? 1,
      pageSize: q.pageSize ?? 20,
    }),
  get: (eventId: string, id: string) => get<Participant>(`/events/${eventId}/participants/${id}`),
  create: (eventId: string, body: ParticipantInput) => post<Participant>(`/events/${eventId}/participants`, body),
  update: (eventId: string, id: string, body: ParticipantInput) =>
    put<Participant>(`/events/${eventId}/participants/${id}`, body),
  remove: (eventId: string, id: string) => del<void>(`/events/${eventId}/participants/${id}`),
  reissueQr: (eventId: string, id: string) =>
    post<{ tokenVersion: number }>(`/events/${eventId}/participants/${id}/qrcode/reissue`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  qrUrl: (eventId: string, id: string, size = 320) =>
    `/api/events/${eventId}/participants/${id}/qrcode.png?size=${size}`,
  importPreview: (eventId: string, rows: ImportRow[]) =>
    post<ImportPreviewResult>(`/events/${eventId}/participants/import/preview`, { rows }),
  importCommit: (eventId: string, rows: ImportRow[]) =>
    post<ImportCommitResult>(`/events/${eventId}/participants/import/commit`, { rows }),
  exportUrl: (eventId: string) => `/api/events/${eventId}/participants/export`,
};

/* ----------------------------- scan ----------------------------- */
export const scanApi = {
  lookup: (eventId: string, body: { token?: string; code?: string }) =>
    post<ScanLookupResult>(`/events/${eventId}/scan/lookup`, body),
  checkin: (eventId: string, body: { token?: string; code?: string; method: 'QR' | 'MANUAL'; requestId?: string }) =>
    post<ScanCheckinResult>(`/events/${eventId}/scan/checkin`, body, {
      'Idempotency-Key': crypto.randomUUID(),
    }),
};

/* ----------------------------- stage ----------------------------- */
export const stageApi = {
  state: (eventId: string) => get<StageState>(`/events/${eventId}/stage/state`),
  skipped: (eventId: string) => get<StageState['preview']>(`/events/${eventId}/stage/skipped`),
  current: (eventId: string) => get<StageState>(`/events/${eventId}/stage/current`),
  enqueue: (eventId: string, body: { token?: string; code?: string; requestId?: string }) =>
    post<StageQueueResult>(`/events/${eventId}/stage/queue`, body, {
      'Idempotency-Key': crypto.randomUUID(),
    }),
  callNext: (eventId: string) =>
    post<StageState>(`/events/${eventId}/stage/call-next`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  complete: (eventId: string, queueId: string) =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/complete`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  cancel: (eventId: string, queueId: string) =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/cancel`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  skip: (eventId: string, queueId: string) =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/skip`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  resume: (eventId: string, queueId: string) =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/resume`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  dequeue: (eventId: string, queueId: string) =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/dequeue`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  move: (eventId: string, queueId: string, direction: 'UP' | 'DOWN') =>
    post<StageState>(`/events/${eventId}/stage/${queueId}/move`, { direction }, { 'Idempotency-Key': crypto.randomUUID() }),
};

/* ----------------------------- rescan requests ----------------------------- */
export const rescanApi = {
  list: (eventId: string, status?: string) =>
    get<RescanRequest[]>(`/events/${eventId}/rescan-requests`, { status: status || undefined }),
  create: (eventId: string, participantId: string, body: { scope: string; reason: string }) =>
    post<RescanRequest>(`/events/${eventId}/participants/${participantId}/rescan-requests`, body, { 'Idempotency-Key': crypto.randomUUID() }),
  approve: (eventId: string, id: string) => post<RescanRequest>(`/events/${eventId}/rescan-requests/${id}/approve`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  reject: (eventId: string, id: string) => post<RescanRequest>(`/events/${eventId}/rescan-requests/${id}/reject`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
  revoke: (eventId: string, id: string) => post<RescanRequest>(`/events/${eventId}/rescan-requests/${id}/revoke`, {}, { 'Idempotency-Key': crypto.randomUUID() }),
};

/* ----------------------------- audit ----------------------------- */
export const auditApi = {
  list: (eventId: string, limit = 100) => get<AuditEntry[]>(`/events/${eventId}/audit`, { limit }),
};

/* ----------------------------- members ----------------------------- */
export const memberApi = {
  list: (eventId: string) => get<Member[]>(`/events/${eventId}/members`),
  candidates: (eventId: string, search = '') =>
    get<StaffCandidate[]>(`/events/${eventId}/members/candidates`, { search: search || undefined }),
  tenantStaff: (eventId: string) => get<StaffCandidate[]>(`/events/${eventId}/staff`),
  createStaff: (eventId: string, body: { displayName: string; username?: string; password?: string; roleCode: string }) =>
    post<StaffCreateResult>(`/events/${eventId}/members/staff`, body),
  add: (eventId: string, body: { userId: string; roleCode: string }) =>
    post<Member>(`/events/${eventId}/members`, body),
  remove: (eventId: string, userId: string, roleCode: string) =>
    del<void>(`/events/${eventId}/members/${userId}/${roleCode}`),
};

/** fetch an authorized image blob (QR png) and return an object URL */
export async function fetchAuthorizedBlob(url: string): Promise<string> {
  const res = await http.get(url.replace(/^\/api/, ''), { responseType: 'blob' });
  return URL.createObjectURL(res.data as Blob);
}

export type { AxiosRequestConfig };
