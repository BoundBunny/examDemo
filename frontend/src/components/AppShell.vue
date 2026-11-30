<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import Icon from './Icon.vue';
import Modal from './Modal.vue';
import { authApi, meApi } from '../api/client';
import { authState, logout, roleHome } from '../stores/auth';
import { toast, toastError } from '../composables/toast';
import { eventState, selectEvent, syncEventList } from '../stores/events';
import { canAccessNav, isPlatformAdmin } from '../utils/permissions';
import brandMarkDark from '../assets/brand/sp-icon.png';

const props = withDefaults(defineProps<{ crumb?: string; activeKey?: string }>(), { crumb: '' });
const route = useRoute();
const router = useRouter();

const drawerOpen = ref(false);
const userMenu = ref(false);

const selectedEvent = computed(() => {
  const raw = route.params.eventId as string | undefined;
  return (
    eventState.list.find((e) => e.id === raw || e.code === raw) ||
    eventState.list.find((e) => e.id === eventState.selectedId)
  );
});
const selectedEventId = computed(
  () => selectedEvent.value?.id || (route.params.eventId as string) || eventState.selectedId || '',
);
const selectedEventKey = computed(() => selectedEvent.value?.code || '');

interface NavItem {
  key: string;
  label: string;
  ic: string;
  badge?: string;
  badgeCls?: string;
  needsEvent?: boolean;
  to: () => string;
}
interface NavGroup {
  label: string;
  items: NavItem[];
}

const navGroups = computed<NavGroup[]>(() => {
  const key = selectedEventKey.value;
  const ev = (suffix: string) => (key ? `/events/${key}${suffix}` : '/events');
  // 按权限过滤：只展示当前用户有权限的菜单，与后端角色门槛保持一致。
  const show = (k: string) => canAccessNav(k, selectedEventId.value || undefined);

  if (isPlatformAdmin()) {
    const items: NavItem[] = [];
    if (show('platform-overview')) items.push({ key: 'platform-overview', label: '运营看板', ic: 'grid', to: () => '/platform/overview' });
    if (show('tenants')) items.push({ key: 'tenants', label: '租户管理', ic: 'building', to: () => '/platform/tenants' });
    if (show('platform-audit')) items.push({ key: 'platform-audit', label: '平台审计', ic: 'history', to: () => '/platform/audit' });
    if (show('platform-accounts')) items.push({ key: 'platform-accounts', label: '平台账号', ic: 'user', to: () => '/platform/accounts' });
    return items.length ? [{ label: '平台', items }] : [];
  }

  const groups: NavGroup[] = [];
  const workbench: NavItem[] = [];
  if (show('dashboard')) workbench.push({ key: 'dashboard', label: '数据看板', ic: 'grid', to: () => '/dashboard' });
  if (show('events')) workbench.push({ key: 'events', label: '活动管理', ic: 'calendar', to: () => '/events' });
  if (show('participants')) workbench.push({ key: 'participants', label: '参与者名录', ic: 'users', needsEvent: true, to: () => ev('/participants') });
  if (workbench.length) groups.push({ label: '工作台', items: workbench });

  const onStage: NavItem[] = [];
  if (show('checkin')) onStage.push({ key: 'checkin', label: '签到台', ic: 'scan', needsEvent: true, to: () => ev('/checkin') });
  if (show('stage')) onStage.push({ key: 'stage', label: '舞台控制', ic: 'mic', needsEvent: true, to: () => ev('/stage') });
  if (show('display')) onStage.push({ key: 'display', label: '现场大屏', ic: 'monitor', needsEvent: true, to: () => ev('/display') });
  if (onStage.length) groups.push({ label: '现场执行', items: onStage });

  const ops: NavItem[] = [];
  if (show('approvals')) ops.push({ key: 'approvals', label: '重扫审批', ic: 'shield', badge: '2', badgeCls: 'red', needsEvent: true, to: () => ev('/approvals') });
  if (show('qr-print')) ops.push({ key: 'qr-print', label: '二维码与补发', ic: 'qr', needsEvent: true, to: () => ev('/qr-print') });
  if (show('student-accounts')) ops.push({ key: 'student-accounts', label: '学生账号', ic: 'users', needsEvent: true, to: () => ev('/student-accounts') });
  if (show('members')) ops.push({ key: 'members', label: '成员与权限', ic: 'user', needsEvent: true, to: () => ev('/members') });
  if (show('audit')) ops.push({ key: 'audit', label: '审计日志', ic: 'history', needsEvent: true, to: () => ev('/audit') });
  if (ops.length) groups.push({ label: '运营管理', items: ops });

  return groups;
});

const active = computed(() => props.activeKey || (route.meta.navKey as string) || '');

const userInitial = computed(() => authState.user?.displayName?.slice(0, 1) || '?');
const roleLabel = computed(() => {
  const map: Record<string, string> = {
    PLATFORM_ADMIN: '平台管理员',
    TENANT_ADMIN: '运营管理员',
    ENTRY_STAFF: '签到工作人员',
    STAGE_STAFF: '舞台工作人员',
    DISPLAY: '大屏设备',
    STUDENT: '学生',
  };
  return map[authState.user?.sysRole || ''] || authState.user?.sysRole || '';
});

const crumbPath = computed(() => {
  const parts = (props.crumb || '').split('/').map((s) => s.trim()).filter(Boolean);
  return parts;
});

function currentEventName(): string {
  return selectedEvent.value?.name || '未选择活动';
}

function onEventChange(e: Event) {
  const v = (e.target as HTMLSelectElement).value || null;
  selectEvent(v);
  const key = eventState.list.find((item) => item.id === v)?.code || v;
  // If we're on an event-scoped page, navigate to the new event's equivalent page.
  if (route.params.eventId && key) {
    const tail = route.path.replace(`/events/${route.params.eventId}`, '');
    router.push(`/events/${key}${tail}`);
  } else if (key) {
    router.push(`/events/${key}`);
  }
}

async function doLogout() {
  await logout();
  router.replace('/login');
}

watch(
  () => route.fullPath,
  () => {
    drawerOpen.value = false;
    userMenu.value = false;
  },
);

const pwdOpen = ref(false);
const pwdCurrent = ref('');
const pwdNew = ref('');
const pwdConfirm = ref('');
const pwdError = ref('');
const pwdSaving = ref(false);

function openPassword() {
  userMenu.value = false;
  pwdCurrent.value = '';
  pwdNew.value = '';
  pwdConfirm.value = '';
  pwdError.value = '';
  pwdOpen.value = true;
}

async function submitPassword() {
  pwdError.value = '';
  if (pwdNew.value.length < 8 || pwdNew.value.length > 72) { pwdError.value = '新密码需为 8-72 位'; return; }
  if (pwdNew.value !== pwdConfirm.value) { pwdError.value = '两次输入的新密码不一致'; return; }
  pwdSaving.value = true;
  try {
    await authApi.changePassword(pwdCurrent.value, pwdNew.value);
    if (authState.user) authState.user.mustChangePassword = false;
    toast.success('密码已修改');
    pwdOpen.value = false;
  } catch (e) {
    pwdError.value = (e as { message?: string })?.message || '修改失败';
  } finally {
    pwdSaving.value = false;
  }
}

// 事件域菜单：无活动时不在前端臆断，而是请求后端网关(/me/active-event)，
// 由其抛出的业务异常(message)经统一拦截器归一化后 toast 出来。
async function navigate(item: NavItem) {
  drawerOpen.value = false;
  if (item.needsEvent && !selectedEventId.value) {
    try {
      const ev = await meApi.activeEvent();
      if (ev?.id) {
        selectEvent(ev.id);
        router.push(item.to());
        return;
      }
    } catch (e) {
      toastError(e);
      return;
    }
  }
  router.push(item.to());
}

function closeUserMenuOnOutsideClick() {
  userMenu.value = false;
}

onMounted(() => {
  syncEventList(authState.events);
  document.addEventListener('click', closeUserMenuOnOutsideClick);
  if (authState.user?.mustChangePassword) pwdOpen.value = true;
});

onBeforeUnmount(() => {
  document.removeEventListener('click', closeUserMenuOnOutsideClick);
});</script>

<template>
  <div class="app">
    <!-- backdrop for mobile drawer -->
    <div v-if="drawerOpen" class="drawer-mask" @click="drawerOpen = false"></div>

    <aside class="sidebar" :class="{ open: drawerOpen }">
      <div class="brand">
        <div class="brand-mark brand-mark-sp"><img :src="brandMarkDark" alt="SP" /></div>
        <div class="brand-text"><strong>SIGNATURE</strong><span>PLATFORM · Ceremony OS</span></div>
      </div>

      <nav class="nav">
        <template v-for="g in navGroups" :key="g.label">
          <div class="nav-label">{{ g.label }}</div>
          <a
            v-for="it in g.items"
            :key="it.key"
            class="nav-item"
            :class="{ active: active === it.key }"
            @click.prevent="navigate(it)"
            role="button"
            tabindex="0"
            @keydown.enter.prevent="navigate(it)"
          >
            <Icon :name="it.ic" />
            <span>{{ it.label }}</span>
            <span v-if="it.badge" class="nav-badge" :class="it.badgeCls">{{ it.badge }}</span>
          </a>
        </template>
      </nav>

      <div class="sidebar-foot">
        <div v-if="authState.user?.sysRole !== 'PLATFORM_ADMIN'" class="event-select">
          <label>当前活动</label>
          <select :value="selectedEventId" @change="onEventChange">
            <option v-if="!eventState.list.length" value="">暂无活动</option>
            <option v-for="ev in eventState.list" :key="ev.id" :value="ev.id">{{ ev.name }}</option>
          </select>
        </div>
        <div class="side-user">
          <span class="avatar gold">{{ userInitial }}</span>
          <div class="su-meta">
            <b>{{ authState.user?.displayName || '未登录' }}</b>
            <span>{{ roleLabel }}</span>
          </div>
          <button class="icon-btn bare" title="退出登录" @click="doLogout"><Icon name="logout" /></button>
        </div>
      </div>
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="crumbs">
          <button class="icon-btn bare drawer-btn" @click="drawerOpen = true"><Icon name="menu" /></button>
          <span class="mobile-brand">SIGNATURE · 毕业典礼</span>
          <div class="path">
            <span><Icon name="grid" /></span>
            <template v-for="(p, i) in crumbPath" :key="i">
              <span style="opacity: 0.5; margin: 0 2px">/</span>
              <span :style="i === crumbPath.length - 1 ? 'color:var(--ink-2);font-weight:600' : ''">{{ p }}</span>
            </template>
          </div>
        </div>
        <div class="top-actions">
          <div class="searchbox">
            <Icon name="search" />
            <input placeholder="搜索参与者、活动或编号…" aria-label="搜索" />
            <kbd>⌘K</kbd>
          </div>
          <button class="icon-btn" title="帮助"><Icon name="help" /></button>
          <button class="icon-btn" title="通知"><Icon name="bell" /><span class="dotred"></span></button>
          <div class="user-chip" @click.stop="userMenu = !userMenu">
            <span class="avatar gold">{{ userInitial }}</span>
            <div class="uc-meta">
              <b>{{ authState.user?.displayName || '未登录' }}</b>
              <span>{{ roleLabel }}</span>
            </div>
            <Icon name="down" />
            <div v-if="userMenu" class="user-menu" @click.stop>
              <router-link :to="roleHome(authState.user?.sysRole)" class="um-item" @click="userMenu = false"><Icon name="user" />个人工作台</router-link>
              <button class="um-item" @click="openPassword"><Icon name="shield" />修改密码</button>
              <button class="um-item danger" @click="doLogout"><Icon name="logout" />退出登录</button>
            </div>
          </div>
        </div>
      </header>

      <main class="content">
        <slot />
      </main>
    </div>

    <Modal v-model="pwdOpen" title="修改密码" subtitle="首次登录或重置密码后需修改">
      <div v-if="pwdError" class="result-banner danger">{{ pwdError }}</div>
      <div class="field"><label>当前密码</label><input v-model="pwdCurrent" class="input" type="password" autocomplete="current-password" /></div>
      <div class="field"><label>新密码（8-72 位）</label><input v-model="pwdNew" class="input" type="password" autocomplete="new-password" /></div>
      <div class="field"><label>确认新密码</label><input v-model="pwdConfirm" class="input" type="password" autocomplete="new-password" /></div>
      <template #footer>
        <button class="btn ghost" @click="pwdOpen = false">稍后</button>
        <button class="btn gold" :disabled="pwdSaving" @click="submitPassword">{{ pwdSaving ? '提交中…' : '确认修改' }}</button>
      </template>
    </Modal>
  </div>
</template>

<style scoped>
.drawer-mask {
  position: fixed;
  inset: 0;
  background: rgba(20, 30, 45, 0.42);
  z-index: 60;
}
.drawer-btn {
  display: none;
  margin-right: 8px;
}
.icon-btn.bare {
  background: transparent;
  border: none;
}
.event-select {
  padding: 10px 12px 6px;
}
.event-select label {
  display: block;
  font-size: 11px;
  letter-spacing: 0.04em;
  color: rgba(255, 255, 255, 0.5);
  margin-bottom: 5px;
}
.event-select select {
  width: 100%;
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.16);
  color: #fff;
  border-radius: 8px;
  padding: 7px 8px;
  font-size: 12.5px;
  outline: none;
}
.event-select select option {
  color: #1b2c3f;
}
.user-chip {
  position: relative;
  cursor: pointer;
}
.user-menu {
  position: absolute;
  right: 0;
  top: calc(100% + 10px);
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 12px;
  box-shadow: var(--sh);
  min-width: 176px;
  padding: 6px;
  z-index: 80;
}
.um-item {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 9px 10px;
  border-radius: 8px;
  border: none;
  background: transparent;
  font-size: 13px;
  color: var(--ink);
  cursor: pointer;
  text-align: left;
}
.um-item:hover {
  background: var(--bg-2);
}
.um-item.danger {
  color: var(--red);
}
@media (max-width: 760px) {
  .drawer-btn {
    display: inline-flex;
  }
  .sidebar.open {
    transform: translateX(0);
    box-shadow: var(--sh-lg);
  }
  .sidebar {
    transform: translateX(-102%);
    transition: transform 0.24s ease;
  }
  .event-select select {
    font-size: 13px;
  }
}
</style>
