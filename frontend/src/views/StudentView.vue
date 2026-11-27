<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { fetchAuthorizedBlob, studentApi } from '../api/client';
import type { StudentEvent } from '../api/types';
import { authState, logout } from '../stores/auth';
import { fmtDateTime } from '../utils/format';
import StatusPill from '../components/StatusPill.vue';

const router = useRouter();
const events = ref<StudentEvent[]>([]);
const selected = ref('');
const current = ref<StudentEvent | null>(null);
const qrUrl = ref('');
const error = ref('');
const qrError = ref('');
const loading = ref(true);
const refreshing = ref(false);
const updatedAt = ref('');
let generation = 0;
let poll: ReturnType<typeof setInterval> | undefined;
let qrLoadedAt = 0;

function releaseQr() {
  if (qrUrl.value) URL.revokeObjectURL(qrUrl.value);
  qrUrl.value = '';
}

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
    if (withQr || !qrUrl.value || Date.now() - qrLoadedAt > 30000) {
      try {
        const image = await fetchAuthorizedBlob(studentApi.qrUrl(id));
        if (requestGeneration !== generation) { URL.revokeObjectURL(image); return; }
        releaseQr();
        qrUrl.value = image;
        qrLoadedAt = Date.now();
        qrError.value = '';
      } catch {
        if (requestGeneration === generation) {
          releaseQr();
          qrError.value = '二维码暂不可用，请刷新或联系管理员确认签发状态。';
        }
      }
    }
  } catch {
    if (requestGeneration === generation) {
      error.value = '未能确认最新状态，请检查网络或联系管理员。';
      current.value = null;
      releaseQr();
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
  qrError.value = '';
  releaseQr();
  void refresh(true);
});

async function signOut() { generation++; releaseQr(); await logout(); await router.replace('/student/login'); }
onMounted(() => {
  void load();
  poll = setInterval(() => { if (document.visibilityState === 'visible') void refresh(); }, 5000);
});
onBeforeUnmount(() => { generation++; if (poll) clearInterval(poll); releaseQr(); });
</script>

<template>
  <div class="student-page">
    <header class="student-header">
      <div class="row"><span class="brand-mark">礼</span><div><b>礼序 · 我的典礼</b><div class="fs12 muted">{{ authState.user?.displayName }} · 学生中心</div></div></div>
      <button class="btn ghost sm" @click="signOut">退出登录</button>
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
        <p class="fs12 muted tc">状态每 5 秒核对一次。资料或凭证有误时，请联系管理员。</p>
      </template>
    </main>
  </div>
</template>

<style scoped>
.student-page { min-height: 100vh; background: var(--bg); }
.student-header { max-width: 800px; margin: auto; padding: 20px; display: flex; justify-content: space-between; align-items: center; gap: 12px; }
.student-header .row { gap: 12px; }
.student-main { max-width: 680px; margin: auto; padding: 8px 16px 48px; }
h1 { font-family: var(--serif); font-size: 26px; margin: 0 0 8px; }
h2 { font-size: 18px; margin: 0; }
.student-qr { width: min(280px, 100%); min-height: 280px; margin: 20px auto; padding: 10px; display: flex; align-items: center; justify-content: center; background: white; border-radius: 12px; }
.student-qr img { width: 100%; height: auto; }
.kv { gap: 16px; }
.kv > :last-child { text-align: right; overflow-wrap: anywhere; }
</style>
