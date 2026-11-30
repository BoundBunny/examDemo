<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import { auditApi, stageApi } from '../api/client';
import type { AuditEntry, StageQueueItem, StageState } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { useRealtime } from '../composables/useRealtime';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';
import { avatarClass, fmtTime, initials, waited } from '../utils/format';

const route = useRoute();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));

const state = ref<StageState | null>(null);
const logs = ref<AuditEntry[]>([]);
const loading = ref(false);
const busy = ref(false);

const tenantId = computed(() => state.value?.tenantId || ev.value?.tenantId || authState.user?.tenantId || '');

const current = computed(() => state.value?.current || null);
const preview = computed<StageQueueItem[]>(() => state.value?.preview || []);
const waitingTotal = computed(() => state.value?.waitingTotal ?? 0);
const completedTotal = computed(() => state.value?.completedTotal ?? 0);
const participantTotal = computed(() => state.value?.participantTotal ?? 0);
const roundProgress = computed(() => {
  const total = participantTotal.value || 0;
  const cur = completedTotal.value || 0;
  return total ? Math.round((cur / total) * 1000) / 10 : 0;
});

async function load() {
  syncEventList(authState.events);
  loading.value = true;
  try {
    state.value = await stageApi.state(eventId.value);
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
  try {
    logs.value = (await auditApi.list(eventId.value, 8)).filter((a) => /stage|call|complete|skip|queue/i.test(a.action));
  } catch {
    logs.value = [];
  }
}

async function callNext() {
  busy.value = true;
  try {
    state.value = await stageApi.callNext(eventId.value);
    toast.success('已呼叫下一位');
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function completeCurrent() {
  if (!current.value) return;
  busy.value = true;
  try {
    state.value = await stageApi.complete(eventId.value, current.value.queueItemId);
    toast.success(`${current.value.name} 已完成授位`);
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function dequeueCurrent() {
  if (!current.value) return;
  busy.value = true;
  try {
    state.value = await stageApi.dequeue(eventId.value, current.value.queueItemId);
    toast.info('已移出舞台');
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function skipItem(q: StageQueueItem) {
  busy.value = true;
  try {
    state.value = await stageApi.skip(eventId.value, q.queueItemId);
    toast.info(`已跳过 ${q.name}`);
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function resumeItem(q: StageQueueItem) {
  busy.value = true;
  try {
    state.value = await stageApi.resume(eventId.value, q.queueItemId);
    toast.success(`已恢复 ${q.name}`);
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function dequeueItem(q: StageQueueItem) {
  busy.value = true;
  try {
    state.value = await stageApi.dequeue(eventId.value, q.queueItemId);
    toast.info(`已移除 ${q.name}`);
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

async function moveItem(q: StageQueueItem, direction: 'UP' | 'DOWN') {
  busy.value = true;
  try {
    state.value = await stageApi.move(eventId.value, q.queueItemId, direction);
    toast.success(`已${direction === 'UP' ? '上移' : '下移'} ${q.name}`);
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

/* enqueue modal */
const enqueueOpen = ref(false);
const enqueueCode = ref('');
const enqueueRequestId = ref('');
const enqueuing = ref(false);
async function doEnqueue() {
  const code = enqueueCode.value.trim();
  if (!code) {
    toast.warn('请输入编号或姓名');
    return;
  }
  enqueuing.value = true;
  try {
    const body: { code: string; requestId?: string } = { code };
    if (enqueueRequestId.value.trim()) body.requestId = enqueueRequestId.value.trim();
    const res = await stageApi.enqueue(eventId.value, body);
    toast.success(`${res.participant.name} 已入队，位置 #${res.position}`);
    enqueueOpen.value = false;
    enqueueCode.value = '';
    enqueueRequestId.value = '';
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    enqueuing.value = false;
  }
}

const rt = useRealtime({
  topic: () => {
    const event = state.value?.eventId || eventId.value;
    return tenantId.value && event ? `/topic/tenant/${tenantId.value}/event/${event}/stage.current` : null;
  },
});
watch(
  () => rt.lastMessage.value,
  () => {
    void load();
  },
);

function logTone(action: string): string {
  if (/complete|done/i.test(action)) return 'blue';
  if (/skip|cancel|dequeue/i.test(action)) return 'red';
  return 'green';
}

onMounted(load);
</script>

<template>
  <AppShell crumb="现场执行 / 舞台控制" active-key="stage">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Stage · 舞台控制台</div>
          <h2>授位舞台控制</h2>
          <p>主舞台 · 第 {{ current?.stageRound || 3 }} 轮 · 操作员 {{ authState.user?.displayName || '—' }}（{{ authState.user?.sysRole || 'STAGE_STAFF' }}）</p>
        </div>
        <div class="head-actions">
          <span class="pill green"><span class="dot"></span>大屏已同步</span>
          <router-link class="btn ghost" :to="`/events/${eventId}/stage-entry`"><Icon name="scan" />手机扫码入队</router-link>
          <button class="btn ghost" @click="enqueueOpen = true"><Icon name="plus" />手动入队</button>
        </div>
      </div>

      <!-- current + next -->
      <div class="grid mb20" style="grid-template-columns: 1.7fr 1fr">
        <div class="card" style="background: linear-gradient(130deg, #1b3550, #122540 60%, #0e1e33); color: #ede3ce; border: 0; padding: 26px 28px; position: relative; overflow: hidden">
          <div style="position: absolute; inset: 0; background: radial-gradient(460px 280px at 88% -10%, rgba(201, 164, 99, 0.3), transparent 62%)"></div>
          <div style="position: relative">
            <div class="row" style="gap: 10px">
              <span class="pill" style="background: rgba(111, 207, 151, 0.18); color: #8fe3af"><span class="dot"></span>ON STAGE · 正在登台</span>
              <span class="fs12" style="color: #93a7bd">{{ loading ? '同步中…' : current ? '已就位' : '待叫号' }}</span>
            </div>
            <template v-if="current">
              <div style="display: flex; align-items: center; gap: 22px; margin-top: 16px">
                <span class="avatar ring" :class="avatarClass(current.name)" style="--av: 78px; font-size: 30px">{{ initials(current.name) }}</span>
                <div>
                  <div class="serif" style="font-size: 42px; letter-spacing: 4px; color: #f5ecd8; line-height: 1">{{ current.name }}</div>
                  <div class="row" style="gap: 14px; margin-top: 10px; font-size: 13px; color: #a9b9ca">
                    <span>{{ current.college }}</span><span style="opacity: 0.4">·</span><span>{{ current.program || '—' }}</span><span style="opacity: 0.4">·</span><span class="mono" style="color: #e0c488">{{ current.code }}</span>
                  </div>
                </div>
              </div>
              <div class="row" style="gap: 10px; margin-top: 24px; flex-wrap: wrap">
                <button class="btn gold" style="height: 46px" :disabled="busy" @click="completeCurrent"><Icon name="checkCircle" />完成授位</button>
                <button class="btn ghost" style="height: 46px; background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); color: #e7dcc6" :disabled="busy" @click="dequeueCurrent"><Icon name="x" />移出舞台</button>
                <router-link class="btn ghost" style="height: 46px; background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); color: #e7dcc6" :to="`/events/${eventId}/participants/${current.participantId}`"><Icon name="external" />详情</router-link>
              </div>
            </template>
            <div v-else style="padding: 30px 0 10px; color: #8fa3ba">
              <div class="serif" style="font-size: 30px; color: #d9cbb0">暂无登台者</div>
              <p class="fs13 mt8">点击右侧「呼叫下一位」从候场队列叫号。</p>
            </div>
          </div>
        </div>

        <div class="card pad" style="display: flex; flex-direction: column">
          <div class="sec-head"><div><div class="sec-title" style="font-size: 16px">下一位</div><div class="sec-sub">队首 · 候场中</div></div><span class="pill amber"><span class="dot"></span>已候场</span></div>
          <template v-if="preview[0]">
            <div class="verify-head" style="padding: 6px 0">
              <span class="avatar" :class="avatarClass(preview[0].name)" style="--av: 54px">{{ initials(preview[0].name) }}</span>
              <div>
                <b style="font-size: 20px">{{ preview[0].name }}</b>
                <span>{{ preview[0].college }} · {{ preview[0].program || '—' }}</span>
                <div class="fs12 muted mt4 mono">公开编号 {{ preview[0].code }}</div>
              </div>
            </div>
            <div class="card pad mt12" style="background: #fbf7ef; border-color: var(--line-2); padding: 12px 14px">
              <div class="between fs12"><span class="muted">入队时间</span><span class="ink2 mono">{{ preview[0].joinedAt ? fmtTime(preview[0].joinedAt) : '—' }}</span></div>
              <div class="between fs12 mt8"><span class="muted">已等待</span><span class="ink2 mono">{{ waited(preview[0].waitedSeconds) }}</span></div>
            </div>
          </template>
          <div v-else class="tc muted" style="padding: 30px 10px">候场队列为空（EMPTY_QUEUE）</div>
          <button class="btn primary block mt16" style="height: 48px; font-size: 15px" :disabled="busy || !preview.length" @click="callNext"><Icon name="play" />呼叫下一位</button>
          <div class="tc fs12 muted mt8">队列剩余 {{ waitingTotal }} 人 · EMPTY_QUEUE 时按钮置灰</div>
        </div>
      </div>

      <!-- queue + rhythm -->
      <div class="grid" style="grid-template-columns: 1.7fr 1fr">
        <div class="card pad">
          <div class="sec-head">
            <div><div class="sec-title">候场队列</div><div class="sec-sub">已签到且已入队 · 按队列顺序叫号</div></div>
            <div class="row" style="gap: 8px"><span class="pill navy">{{ waitingTotal }} 人候场</span><button class="btn sm ghost" @click="load"><Icon name="refresh" />刷新</button></div>
          </div>
          <div class="table-wrap">
            <table class="tbl tight">
              <thead><tr><th style="width: 40px">#</th><th>参与者</th><th>学院</th><th>入队时间</th><th>状态</th><th style="text-align: right">操作</th></tr></thead>
              <tbody>
                <tr v-for="(q, i) in preview" :key="q.queueItemId" :style="i === 0 ? 'background:#FBF6EC' : ''">
                  <td class="idx">{{ String(i + 1).padStart(2, '0') }}</td>
                  <td><div class="name-cell"><span class="avatar" :class="avatarClass(q.name)">{{ initials(q.name) }}</span><div><div class="nm">{{ q.name }}</div><div class="sub mono">{{ q.code }}</div></div></div></td>
                  <td>{{ q.college }}</td>
                  <td class="num">{{ q.joinedAt ? fmtTime(q.joinedAt) : '—' }}</td>
                  <td><StatusPill :status="q.status" /></td>
                  <td>
                    <div class="row-actions">
                      <button class="btn sm primary" :disabled="busy" @click="callNext">呼叫</button>
                      <button v-if="q.status === 'WAITING' && i > 0" class="btn sm ghost" title="上移" :disabled="busy" @click="moveItem(q, 'UP')"><Icon name="up" /></button>
                      <button v-if="q.status === 'WAITING' && i < preview.length - 1" class="btn sm ghost" title="下移" :disabled="busy" @click="moveItem(q, 'DOWN')"><Icon name="up" style="transform: rotate(180deg)" /></button>
                      <button v-if="q.status === 'SKIPPED'" class="btn sm ghost" title="恢复" :disabled="busy" @click="resumeItem(q)"><Icon name="refresh" /></button>
                      <button v-else class="btn sm ghost" title="跳过" :disabled="busy" @click="skipItem(q)"><Icon name="up" /></button>
                      <button class="btn sm ghost" title="移出" :disabled="busy" @click="dequeueItem(q)"><Icon name="more" /></button>
                    </div>
                  </td>
                </tr>
                <tr v-if="!preview.length"><td colspan="6" class="tc muted" style="padding: 28px">候场队列为空</td></tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">舞台节奏</div><span class="pill green">正常</span></div>
            <div class="between fs12 muted mb8"><span>本轮进度</span><span><b class="ink2">{{ completedTotal }}</b> / {{ participantTotal }}</span></div>
            <div class="progress mb16"><i :style="{ width: roundProgress + '%' }"></i></div>
            <div class="grid g2" style="gap: 12px">
              <div class="card pad" style="padding: 14px; box-shadow: none; background: #fbf7ef"><div class="fs12 muted">已候场</div><div class="serif" style="font-size: 22px; margin-top: 2px">{{ waitingTotal }}</div></div>
              <div class="card pad" style="padding: 14px; box-shadow: none; background: #fbf7ef"><div class="fs12 muted">已完成授位</div><div class="serif" style="font-size: 22px; margin-top: 2px">{{ completedTotal }}</div></div>
              <div class="card pad" style="padding: 14px; box-shadow: none; background: #fbf7ef"><div class="fs12 muted">参与者总数</div><div class="serif" style="font-size: 22px; margin-top: 2px">{{ participantTotal }}</div></div>
              <div class="card pad" style="padding: 14px; box-shadow: none; background: #fbf7ef"><div class="fs12 muted">当前轮次</div><div class="serif" style="font-size: 22px; margin-top: 2px">第 {{ current?.stageRound || 3 }} 轮</div></div>
            </div>
          </div>

          <div class="card pad">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">本轮操作日志</div><router-link class="link-more" :to="`/events/${eventId}/audit`">全部<Icon name="right" /></router-link></div>
            <div class="tl">
              <div v-for="l in logs" :key="l.id" class="tl-item" :class="logTone(l.action)">
                <div class="tl-time">{{ fmtTime(l.createdAt) }}</div>
                <div class="tl-title">{{ l.participantName || l.actorName }} · {{ l.action }}</div>
                <div class="tl-desc">{{ l.outcome }} {{ l.resultCode ? '· ' + l.resultCode : '' }}</div>
              </div>
              <div v-if="!logs.length" class="tc muted fs12" style="padding: 20px">暂无舞台操作日志</div>
            </div>
          </div>
        </div>
      </div>
    </main>

    <Modal v-model="enqueueOpen" title="手动入队" subtitle="通过公开编号 / 姓名加入候场队列">
      <div class="field"><label>参与者编号 / 姓名</label><input v-model="enqueueCode" class="input" placeholder="如 A-014 或 G2024-0001" @keyup.enter="doEnqueue" /></div>
      <div class="field"><label>重扫许可编号（可选）</label><input v-model="enqueueRequestId" class="input mono" placeholder="已完成上台者需管理员批准后可重新入队" /></div>
      <p class="fs12 muted">仅已签到的参与者可加入候场队列；重复入队将被拦截。</p>
      <template #footer>
        <button class="btn ghost" @click="enqueueOpen = false">取消</button>
        <button class="btn primary" :disabled="enqueuing" @click="doEnqueue">{{ enqueuing ? '入队中…' : '加入队列' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>
