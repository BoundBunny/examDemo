/* ============================================================
   Simple reactive auth store (no pinia)
   ============================================================ */
import { computed, reactive } from 'vue';
import { authApi, setAccessToken, TOKEN_KEY, getAccessToken } from '../api/client';
import type { EventSummary, MeResult, User } from '../api/types';

const TOKEN_STORAGE = TOKEN_KEY;
const CSRF_STORAGE = 'lixu_csrf';

interface AuthState {
  user: User | null;
  events: EventSummary[];
  memberships: MeResult['memberships'];
  ready: boolean;
  loading: boolean;
}

export const authState = reactive<AuthState>({
  user: null,
  events: [],
  memberships: [],
  ready: false,
  loading: false,
});

export const isAuthenticated = computed(() => !!authState.user);

export function roleHome(role: string | undefined | null): string {
  if (role === 'PLATFORM_ADMIN') return '/platform/overview';
  if (role === 'STUDENT') return '/student';
  return '/dashboard';
}

export function loadStoredToken() {
  const token = localStorage.getItem(TOKEN_STORAGE);
  if (token) setAccessToken(token);
  return token;
}

export function persistToken(token: string) {
  localStorage.setItem(TOKEN_STORAGE, token);
  setAccessToken(token);
}

export function clearAuth() {
  localStorage.removeItem(TOKEN_STORAGE);
  localStorage.removeItem('lixu_event_id');
  document.cookie = `${CSRF_STORAGE}=; path=/; Max-Age=0`;
  setAccessToken(null);
  authState.user = null;
  authState.events = [];
  authState.memberships = [];
  authState.ready = false;
}

export async function login(username: string, password: string, tenantCode = '', student = false) {
  const res = student
    ? await authApi.studentLogin(username, password, tenantCode)
    : await authApi.login(username, password, tenantCode || undefined);
  persistToken(res.accessToken);
  if (res.csrfToken) {
    document.cookie = `${CSRF_STORAGE}=${encodeURIComponent(res.csrfToken)}; path=/; SameSite=Lax`;
  }
  authState.user = res.user;
  await hydrateMe();
  return res.user;
}

/** load current user + accessible events */
export async function hydrateMe() {
  const me = await authApi.me();
  authState.user = me.user;
  authState.events = me.events ?? [];
  authState.memberships = me.memberships ?? [];
  authState.ready = true;
  return me;
}

/** attempt to restore a session from a stored token on app boot */
export async function bootstrapAuth(): Promise<boolean> {
  const token = getAccessToken() || loadStoredToken();
  if (!token) {
    authState.ready = true;
    return false;
  }
  authState.loading = true;
  try {
    await hydrateMe();
    return true;
  } catch {
    clearAuth();
    return false;
  } finally {
    authState.loading = false;
    authState.ready = true;
  }
}

export async function logout() {
  try {
    await authApi.logout();
  } catch {
    /* ignore */
  }
  clearAuth();
}
