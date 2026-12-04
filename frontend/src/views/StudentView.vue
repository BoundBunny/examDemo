<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { authApi, studentApi } from '../api/client';
import type { StudentEvent } from '../api/types';
import { authState, logout } from '../stores/auth';
import { fmtDateTime } from '../utils/format';
import { toast, toastError } from '../composables/toast';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import { useQrImage } from '../composables/useQrImage';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import { workspacePalette } from '../stores/palette';
import BrandLogo from '../components/BrandLogo.vue';

const router = useRouter();
const events = ref<StudentEvent[]>([]);
const selected = ref('');
const current = ref<StudentEvent | null>(null);
const journeyProgress = computed(() => {
  if (!current.value) return 0;
  if (['ON_STAGE', 'DONE'].includes(current.value.stageStatus)) return 3;
  if (current.value.stageStatus === 'WAITING') return 2;
  return current.value.checkedIn ? 1.35 : 0;
});
const journeyLabel = computed(() => {
  if (!current.value) return '等待活动资料';
  const states: Record<string, string> = { ON_STAGE: '正在授位', DONE: '授位完成', WAITING: '已加入候场队列', SKIPPED: '暂时跳过，请联系工作人员', CANCELLED: '已移出队列，请联系工作人员' };
  return states[current.value.stageStatus] || (current.value.checkedIn ? '已签到，等待入队' : '出示二维码，开启你的典礼旅程');
});
const journeyPulse = ref(0);
watch(() => current.value?.stageStatus, (next, previous) => { if (previous && next !== previous && ['ON_STAGE', 'DONE'].includes(next || '')) journeyPulse.value++; });
const { url: qrUrl, failed: qrFailed, reload: reloadQr } = useQrImage(() =>
  current.value ? studentApi.qrUrl(current.value.eventId) : '',
);
const qrError = computed(() => qrFailed.value ? '二维码暂不可用，请刷新或联系管理员确认签发状态。' : '');
const error = ref('');
const loading = ref(true);
const refreshing = ref(false);
const updatedAt = ref('');
let generation = 0;
let poll: ReturnType<typeof setInterval> | undefined;

async function refresh(withQr = false) {
  if (!selected.value || refreshing.value) return;
  const id = selected.value;
  const requestGeneration = generation;
  refreshing.value = true;
  try {
    const result = await studentApi.event(id);
    if (requestGeneration !== generation) return;
    current.value = result;
    error.value = '';
    updatedAt.value = new Date().toLocaleTimeString();
    if (withQr) await reloadQr();
  } catch {
    if (requestGeneration === generation) {
      error.value = '未能确认最新状态，请检查网络或联系管理员。';
      current.value = null;
    }
  } finally {
    if (requestGeneration === generation) refreshing.value = false;
  }
}

async function load() {
  loading.value = true;
  const requestGeneration = generation;
  try {
    const result = await studentApi.events();
    if (requestGeneration !== generation) return;
    events.value = result;
    if (!selected.value && result.length) selected.value = result[0].eventId;
    error.value = '';
  } catch {
    if (requestGeneration === generation) error.value = '活动加载失败，请稍后重试或联系管理员。';
  } finally {
    if (requestGeneration === generation) loading.value = false;
  }
}

watch(selected, () => {
  generation++;
  refreshing.value = false;
  current.value = null;
  updatedAt.value = '';
  void refresh(true);
});

async function signOut() { generation++; current.value = null; await logout(); await router.replace('/student/login'); }

const showPassword = ref(false);
const showPasswordNotice = ref(false);
const firstPasswordChange = computed(() => authState.user?.sysRole === 'STUDENT' && Boolean(authState.user.mustChangePassword));
const passwordReminder = computed(() => Boolean(authState.user?.mustChangePassword) && !showPasswordNotice.value && !showPassword.value);

watch(() => [authState.user?.tenantId, authState.user?.id, authState.user?.mustChangePassword] as const, ([tenantId, userId, mustChangePassword]) => {
  showPasswordNotice.value = false;
  if (!userId || !mustChangePassword) return;
  const key = `signature-pencil:password-notice:${encodeURIComponent(tenantId || '')}:${encodeURIComponent(userId)}`;
  try {
    if (localStorage.getItem(key) === 'shown') return;
    localStorage.setItem(key, 'shown');
  } catch { /* A blocked browser store must not prevent the password reminder. */ }
  showPasswordNotice.value = true;
}, { immediate: true });
const currentPassword = ref('');
const newPassword = ref('');
const confirmPassword = ref('');
const passwordError = ref('');
const savingPassword = ref(false);

function openPassword() {
  showPasswordNotice.value = false;
  currentPassword.value = '';
  newPassword.value = '';
  confirmPassword.value = '';
  passwordError.value = '';
  showPassword.value = true;
}

async function submitPassword() {
  passwordError.value = '';
  if (newPassword.value.length < 8 || newPassword.value.length > 72) {
    passwordError.value = '新密码需为 8-72 位'; return;
  }
  if (newPassword.value !== confirmPassword.value) {
    passwordError.value = '两次输入的新密码不一致'; return;
  }
  if (!firstPasswordChange.value && !currentPassword.value) {
    passwordError.value = '请输入当前密码'; return;
  }
  savingPassword.value = true;
  try {
    await authApi.changePassword(firstPasswordChange.value ? undefined : currentPassword.value, newPassword.value);
    if (authState.user) authState.user.mustChangePassword = false;
    toast.success('密码已修改');
    showPassword.value = false;
  } catch (e) {
    passwordError.value = (e as { message?: string })?.message || '修改失败，请稍后重试';
  } finally {
    savingPassword.value = false;
  }
}

onMounted(() => {
  void load();
  poll = setInterval(() => { if (document.visibilityState === 'visible') void refresh(); }, 60_000);
});
onBeforeUnmount(() => { generation++; if (poll) clearInterval(poll); });
</script>

<template>
  <div class="student-page workspace-theme" :data-palette="workspacePalette">
    <header class="student-header">
      <div class="student-brand-meta"><BrandLogo compact /><div><b>我的典礼</b><div class="fs12 muted">{{ authState.user?.displayName }} · 学生中心</div></div></div>
      <div class="row gap8"><button class="btn ghost sm password-trigger" :aria-label="passwordReminder ? '修改密码，初始密码待修改' : '修改密码'" @click="openPassword">修改密码<span v-if="passwordReminder" class="password-reminder" aria-hidden="true"></span></button><button class="btn ghost sm" @click="signOut">退出登录</button></div>
    </header>
    <main class="student-main">
      <section class="card pad mb20">
        <h1>我的入场凭证</h1>
        <p class="muted fs13 mt8">向工作人员出示二维码，由工作人员核对后完成签到与入队。</p>
        <label for="student-event" class="fs13">我的活动</label>
        <select id="student-event" v-model="selected" class="input mt8" :disabled="loading || !events.length">
          <option v-for="event in events" :key="event.eventId" :value="event.eventId">{{ event.eventName }}</option>
        </select>
      </section>
      <div v-if="loading" class="card pad tc">正在加载活动…</div>
      <div v-else-if="error" class="card pad" role="alert"><p>{{ error }}</p><button class="btn ghost mt12" @click="selected ? refresh(true) : load()">重试</button></div>
      <div v-else-if="!events.length" class="card pad tc">暂未关联活动档案，请联系发放账号的管理员。</div>
      <template v-if="current">
        <section class="card pad tc mb20">
          <h2>{{ current.name }}</h2><p class="mono muted mt8">{{ current.code }}</p>
          <div class="student-qr"><img v-if="qrUrl" :src="qrUrl" alt="本人签到与舞台入队二维码" width="260" height="260" /><p v-else>{{ qrError || '正在加载二维码…' }}</p></div>
          <p class="fs12 muted">签到与舞台入队共用此码，请勿转发。</p>
          <button class="btn ghost sm mt16" :disabled="refreshing" @click="refresh(true)">{{ refreshing ? '刷新中…' : '刷新二维码与状态' }}</button>
        </section>
        <section class="card workspace-scene-card mb20" aria-label="我的典礼旅程">
          <div class="scene-heading"><div><h3>我的典礼旅程</h3><p aria-live="polite">{{ journeyLabel }}</p></div></div>
          <QrStageCanvas :progress="journeyProgress" :mode="current.stageStatus === 'DONE' ? 2 : current.stageStatus === 'ON_STAGE' ? 1 : 0" :pulse="journeyPulse" :label="journeyLabel" />
          <div class="workspace-state-steps"><span :class="{ active: current.checkedIn }">签到</span><span :class="{ active: current.stageStatus === 'WAITING' }">候场</span><span :class="{ active: ['ON_STAGE', 'DONE'].includes(current.stageStatus) }">授位</span><span :class="{ active: current.stageStatus === 'DONE' }">完成</span></div>
        </section>
        <section class="card pad mb20">
          <div class="between mb16"><h2>我的状态</h2><span class="fs11 muted">确认于 {{ updatedAt || '—' }}</span></div>
          <div class="kv"><span class="k">签到</span><StatusPill :status="current.checkedIn ? 'CHECKED_IN' : 'NOT_CHECKED_IN'" /></div>
          <div class="kv"><span class="k">签到时间</span><span>{{ fmtDateTime(current.checkedInAt) }}</span></div>
          <div class="kv"><span class="k">上台状态</span><StatusPill :status="current.stageStatus" :label="current.stageStatus === 'NONE' ? '未入队' : current.stageStatus === 'CANCELLED' ? '已移出队列' : ''" /></div>
          <div class="kv"><span class="k">场地</span><span>{{ current.venue || '待通知' }}</span></div>
          <div class="kv"><span class="k">开始时间</span><span>{{ fmtDateTime(current.startsAt) }}</span></div>
          <div class="kv"><span class="k">学院 / 专业</span><span>{{ [current.college, current.program].filter(Boolean).join(' / ') || '—' }}</span></div>
          <div class="kv"><span class="k">座位</span><span>{{ current.seatNo || '—' }}</span></div>
        </section>
        <p class="fs12 muted tc">二维码每 60 秒刷新，状态每 60 秒核对一次。资料或凭证有误时，请联系管理员。</p>
      </template>
    </main>

    <Modal v-model="showPasswordNotice" title="请先修改初始密码" :width="440">
      <p class="fs13 muted">为保护本人二维码与个人信息，首次登录后请设置自己的密码。</p>
      <template #footer>
        <button class="btn ghost" @click="showPasswordNotice = false">稍等</button>
        <button class="btn gold" @click="openPassword">立即修改</button>
      </template>
    </Modal>

    <Modal v-model="showPassword" title="修改密码" :subtitle="firstPasswordChange ? '首次设置仅需填写新密码' : ''">
      <div v-if="passwordError" class="result-banner danger">{{ passwordError }}</div>
      <div v-if="!firstPasswordChange" class="field"><label>当前密码</label><input v-model="currentPassword" class="input" type="password" autocomplete="current-password" /></div>
      <div class="field"><label>新密码（8-72 位）</label><input v-model="newPassword" class="input" type="password" autocomplete="new-password" /></div>
      <div class="field"><label>确认新密码</label><input v-model="confirmPassword" class="input" type="password" autocomplete="new-password" /></div>
      <template #footer>
        <button class="btn ghost" @click="showPassword = false">取消</button>
        <button class="btn gold" :disabled="savingPassword" @click="submitPassword">{{ savingPassword ? '提交中…' : '确认修改' }}</button>
      </template>
    </Modal>
  </div>
</template>

<style scoped>
.student-page { min-height: 100vh; background: var(--bg); }
.student-header { max-width: 800px; margin: auto; padding: 20px; display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.student-header .row { gap: 12px; }
.student-header .gap8 { gap: 8px; }
.password-trigger { position: relative; }
.password-reminder { position: absolute; top: -3px; right: -3px; width: 8px; height: 8px; border-radius: 50%; background: var(--red); box-shadow: 0 0 0 2px var(--bg); pointer-events: none; }
.student-main { max-width: 680px; margin: auto; padding: 8px 16px 48px; }
h1 { font-family: var(--serif); font-size: 26px; margin: 0 0 8px; }
h2 { font-size: 18px; margin: 0; }
.student-qr { width: min(280px, 100%); min-height: 280px; margin: 20px auto; padding: 10px; display: flex; align-items: center; justify-content: center; background: white; border-radius: 12px; }
.student-qr img { width: 100%; height: auto; }
.kv { gap: 16px; }
.kv > :last-child { text-align: right; overflow-wrap: anywhere; }
</style>
