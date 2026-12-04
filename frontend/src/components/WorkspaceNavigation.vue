<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import Icon from './Icon.vue';
import Modal from './Modal.vue';
import { authApi, meApi } from '../api/client';
import { authState, logout } from '../stores/auth';
import { toast, toastError } from '../composables/toast';
import { eventState, selectEvent, syncEventList } from '../stores/events';
import { canAccessNav, currentRoleLabel, isPlatformAdmin, myEventRoles } from '../utils/permissions';
import BrandLogo from './BrandLogo.vue';
import { useLiquidNavigation } from '../composables/useLiquidNavigation';
import { workspacePalette } from '../stores/palette';

const route = useRoute();
const router = useRouter();

const navBar = ref<HTMLElement | null>(null);
const liquid = useLiquidNavigation(navBar);
const userMenu = ref(false);
let navigationRequest = 0;
let cancelScroll = () => {};

// Finish scrolling on the existing page before a shorter destination can clamp it.
function scrollToTop(): Promise<boolean> {
  cancelScroll();
  const start = window.scrollY;
  if (start <= 1 || matchMedia('(prefers-reduced-motion: reduce)').matches) {
    window.scrollTo({ top: 0, behavior: 'instant' });
    return Promise.resolve(true);
  }
  return new Promise(resolve => {
    const began = performance.now();
    const duration = Math.min(680, 340 + start * .12);
    let frame = 0;
    cancelScroll = () => {
      cancelAnimationFrame(frame);
      cancelScroll = () => {};
      resolve(false);
    };
    function tick(now: number) {
      const progress = Math.min(1, (now - began) / duration);
      // Smooth acceleration and deceleration avoid a jolt at either end.
      const eased = progress * progress * progress * (progress * (progress * 6 - 15) + 10);
      window.scrollTo({ top: start * (1 - eased), behavior: 'instant' });
      if (progress < 1) frame = requestAnimationFrame(tick);
      else {
        cancelScroll = () => {};
        resolve(true);
      }
    }
    frame = requestAnimationFrame(tick);
  });
}

async function navigateTo(path: string, request = ++navigationRequest) {
  if (request !== navigationRequest || !await scrollToTop() || request !== navigationRequest) return;
  if (route.fullPath !== path) await router.push(path);
}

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
  // 按岗位页面策略过滤菜单；共用只读接口的授权范围可能更宽。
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
  if (show('stage')) onStage.push({ key: 'stage', label: myEventRoles(selectedEventId.value).includes('STAGE_STAFF') || authState.user?.sysRole === 'TENANT_ADMIN' ? '舞台控制' : '候场队列', ic: 'mic', needsEvent: true, to: () => ev('/stage') });
  if (show('display')) onStage.push({ key: 'display', label: '现场大屏', ic: 'monitor', needsEvent: true, to: () => ev('/display') });
  if (onStage.length) groups.push({ label: '现场执行', items: onStage });

  const ops: NavItem[] = [];
  if (show('approvals')) ops.push({ key: 'approvals', label: '重扫审批', ic: 'shield', needsEvent: true, to: () => ev('/approvals') });
  if (show('qr-print')) ops.push({ key: 'qr-print', label: '二维码与补发', ic: 'qr', needsEvent: true, to: () => ev('/qr-print') });
  if (show('student-accounts')) ops.push({ key: 'student-accounts', label: '学生账号', ic: 'users', needsEvent: true, to: () => ev('/student-accounts') });
  if (show('members')) ops.push({ key: 'members', label: '成员与权限', ic: 'user', needsEvent: true, to: () => ev('/members') });
  if (show('audit')) ops.push({ key: 'audit', label: '审计日志', ic: 'history', needsEvent: true, to: () => ev('/audit') });
  if (ops.length) groups.push({ label: '运营管理', items: ops });

  return groups;
});

const active = computed(() => (route.meta.navKey as string) || '');

const userInitial = computed(() => authState.user?.displayName?.slice(0, 1) || '?');
const roleLabel = computed(() => currentRoleLabel(selectedEventId.value));

const primaryNav = computed(() => navGroups.value.flatMap(group => group.items));
watch([active, primaryNav], () => liquid.refresh(), { flush: 'post' });
function backToTop() { navigationRequest++; void scrollToTop(); }
function onEscape(event: KeyboardEvent) {
  if (event.key === 'Escape' && userMenu.value) { userMenu.value = false; navBar.value?.querySelector<HTMLButtonElement>('.liquid-account')?.focus(); }
}

function onEventChange(e: Event) {
  const v = (e.target as HTMLSelectElement).value || null;
  selectEvent(v);
  const key = eventState.list.find((item) => item.id === v)?.code || v;
  // If we're on an event-scoped page, navigate to the new event's equivalent page.
  if (route.params.eventId && key) {
    const tail = route.path.replace(`/events/${route.params.eventId}`, '');
    void navigateTo(`/events/${key}${tail}`);
  }
}

async function doLogout() {
  await logout();
  router.replace('/login');
}

watch(
  () => route.fullPath,
  () => {
    userMenu.value = false;
    navigationRequest++;
    cancelScroll();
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
  const request = ++navigationRequest;
  cancelScroll();
  if (item.needsEvent && !selectedEventId.value) {
    try {
      const ev = await meApi.activeEvent();
      if (ev?.id) {
        if (request !== navigationRequest) return;
        selectEvent(ev.id);
        await navigateTo(item.to(), request);
        return;
      }
    } catch (e) {
      toastError(e);
      return;
    }
  }
  await navigateTo(item.to(), request);
}

function closeUserMenuOnOutsideClick() {
  userMenu.value = false;
}

onMounted(() => {
  syncEventList(authState.events);
  document.addEventListener('click', closeUserMenuOnOutsideClick);
  document.addEventListener('keydown', onEscape);
  if (authState.user?.mustChangePassword) pwdOpen.value = true;
});

onBeforeUnmount(() => {
  navigationRequest++;
  cancelScroll();
  document.removeEventListener('click', closeUserMenuOnOutsideClick);
  document.removeEventListener('keydown', onEscape);
});
</script>

<template>
  <div class="workspace-navigation workspace-theme" :data-palette="workspacePalette">
    <a class="workspace-skip" href="#workspace-content">跳至页面内容</a>
    <div class="liquid-nav-dock">
      <nav ref="navBar" class="liquid-bar" aria-label="主工作台导航">
        <span class="liquid-sheen" aria-hidden="true"></span>
        <button class="liquid-brand" aria-label="signature pencil，返回顶部" data-tip="返回顶部" @click="backToTop">
          <BrandLogo inverse compact />
          <span class="liquid-wordmark" data-collapse data-width="132" data-margin="8">signature pencil</span>
        </button>
        <div class="liquid-links">
          <span class="liquid-nav-pill" aria-hidden="true"></span>
          <a v-for="item in primaryNav" :key="item.key" :href="item.to()" class="liquid-link"
            :class="{ active: active === item.key }" :aria-current="active === item.key ? 'page' : undefined"
            :aria-label="item.label" :title="item.label" @click.prevent="navigate(item)">
            <Icon :name="item.ic" />
            <span class="liquid-label" data-collapse :data-width="item.label.length * 13" data-margin="7">{{ item.label }}</span>
            <span v-if="item.key === 'qr-print'" class="liquid-ico-dot" aria-hidden="true"></span>
          </a>
        </div>
        <div class="liquid-profile">
          <span class="liquid-event" data-collapse data-width="118">{{ selectedEvent?.code || (isPlatformAdmin() ? '平台工作台' : '未选择活动') }}</span>
          <button class="liquid-account" aria-label="个人信息" data-tip="个人信息"
            :aria-expanded="userMenu" aria-controls="workspace-account-menu" @click.stop="userMenu = !userMenu">
            <span class="avatar">{{ userInitial }}</span>
          </button>
        </div>
        <div v-if="userMenu" id="workspace-account-menu" class="workspace-menu" @click.stop>
          <div class="workspace-menu-heading"><b>{{ authState.user?.displayName }}</b><span>{{ roleLabel }}</span></div>
          <div v-if="!isPlatformAdmin()" class="workspace-event-select">
            <label for="workspace-event">当前活动</label>
            <select id="workspace-event" :value="selectedEventId" @change="onEventChange">
              <option value="" disabled>请选择活动</option>
              <option v-for="event in eventState.list" :key="event.id" :value="event.id">{{ event.name }}</option>
            </select>
          </div>
          <div class="workspace-account-actions">
            <button @click="openPassword"><Icon name="shield" />修改密码</button>
            <button @click="doLogout"><Icon name="logout" />退出登录</button>
          </div>
        </div>
      </nav>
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
