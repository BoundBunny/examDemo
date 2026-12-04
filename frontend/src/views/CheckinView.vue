<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import AppShell from '../components/AppShell.vue';
import CameraScanner from '../components/CameraScanner.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import { eventApi, scanApi } from '../api/client';
import type { Participant, StatsOverview } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';
import { canAccessNav, currentRoleLabel } from '../utils/permissions';
import { avatarClass, fmtTime, initials, pct } from '../utils/format';

const route = useRoute();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));

const stats = ref<StatsOverview | null>(null);
const query = ref('');
const looking = ref(false);
const confirming = ref(false);
const checkinPulse = ref(0);

const current = ref<Participant | null>(null);
const scannedToken = ref<string | null>(null);
const scanNotice = ref('');
const conflict = ref<{ code: string; message: string } | null>(null);
const success = ref<{ name: string; code: string; at: string; autoQueued: boolean } | null>(null);

interface RecentRow {
  time: string;
  name: string;
  code: string;
  ok: boolean;
}
const recent = ref<RecentRow[]>([]);
const reentryRequestId = ref('');

const checkinRate = computed(() => (stats.value ? pct(stats.value.checkedIn, stats.value.total) : 0));
const pending = computed(() => stats.value?.notCheckedIn ?? 0);

async function loadStats() {
  syncEventList(authState.events);
  try {
    stats.value = await eventApi.overview(eventId.value);
  } catch {
    /* ignore, KPIs fall back to 0 */
  }
}

async function lookup(body?: { token?: string; code?: string }) {
  const payload = body ?? { code: query.value.trim() };
  if (!payload.token && !payload.code) {
    toast.warn('请输入公开编号或姓名');
    return;
  }
  looking.value = true;
  conflict.value = null;
  success.value = null;
  scannedToken.value = payload.token ?? null;
  try {
    const res = await scanApi.lookup(eventId.value, payload);
    current.value = res.participant;
    scanNotice.value = payload.token ? '已通过摄像头识别二维码' : '已按编号查询';
  } catch (e) {
    current.value = null;
    scannedToken.value = null;
    conflict.value = { code: (e as { code?: string }).code || 'NOT_FOUND', message: (e as Error).message || '未找到该参与者' };
    toastError(e);
  } finally {
    looking.value = false;
  }
}

function onDetected(text: string) {
  scanNotice.value = '已识别二维码，正在查询…';
  void lookup({ token: text });
}

function onScannerError(msg: string) {
  scanNotice.value = msg;
}

function reset() {
  current.value = null;
  scannedToken.value = null;
  scanNotice.value = '';
  query.value = '';
  conflict.value = null;
}

async function confirmCheckin() {
  if (!current.value) return;
  confirming.value = true;
  conflict.value = null;
  try {
    const body: { token?: string; code?: string; method: 'QR' | 'MANUAL'; requestId?: string } = scannedToken.value
      ? { token: scannedToken.value, method: 'QR' }
      : { code: current.value.code, method: 'MANUAL' };
    if (reentryRequestId.value.trim()) body.requestId = reentryRequestId.value.trim();
    const res = await scanApi.checkin(eventId.value, body);
    checkinPulse.value++;
    const at = fmtTime(res.checkedInAt);
    success.value = { name: res.participant.name, code: res.participant.code, at, autoQueued: res.autoQueued };
    recent.value.unshift({ time: at, name: res.participant.name, code: res.participant.code, ok: true });
    toast.success(`签到成功：${res.participant.name}`);
    current.value = null;
    scannedToken.value = null;
    query.value = '';
    reentryRequestId.value = '';
    await loadStats();
  } catch (e) {
    const code = (e as { code?: string }).code || 'ERROR';
    conflict.value = { code, message: (e as Error).message || '签到失败' };
    if (code === 'ALREADY_CHECKED_IN') {
      if (current.value) recent.value.unshift({ time: fmtTime(new Date().toISOString()), name: current.value.name, code: current.value.code, ok: false });
    }
    toastError(e);
  } finally {
    confirming.value = false;
  }
}

onMounted(async () => {
  await loadStats();
});
</script>

<template>
  <AppShell crumb="现场执行 / 签到台" active-key="checkin">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Check-in · 现场签到台</div>
          <h2>扫码签到</h2>
          <p>ENTRY #1 · {{ ev?.venue || '签到点' }} · 操作员 {{ authState.user?.displayName || '—' }}（{{ currentRoleLabel(eventId) }}）</p>
        </div>
        <div class="head-actions">
          <span class="pill green"><span class="dot"></span>设备在线 · ENTRY-01</span>
          <router-link v-if="canAccessNav('stage-entry', eventId)" class="btn ghost" :to="`/events/${eventId}/stage-entry`"><Icon name="scan" />扫码入队</router-link>
          <button class="btn ghost" @click="loadStats"><Icon name="refresh" />同步数据</button>
        </div>
      </div>

      <div class="kpi-grid mb20" style="grid-template-columns: repeat(4, 1fr)">
        <div class="kpi">
          <div class="k-top"><span>今日已签到</span><span class="k-ico"><Icon name="checkCircle" /></span></div>
          <div class="k-val">{{ stats?.checkedIn ?? 0 }}</div>
          <div class="k-foot">签到率 {{ checkinRate }}%</div>
        </div>
        <div class="kpi">
          <div class="k-top"><span>待签到</span><span class="k-ico"><Icon name="clock" /></span></div>
          <div class="k-val">{{ pending }}</div>
          <div class="k-foot">本签到点剩余</div>
        </div>
        <div class="kpi">
          <div class="k-top"><span>正在上台</span><span class="k-ico"><Icon name="mic" /></span></div>
          <div class="k-val">{{ stats?.onStage ?? 0 }}</div>
          <div class="k-foot" style="color: var(--amber)">候场 {{ stats?.waiting ?? 0 }} 人</div>
        </div>
        <div class="kpi accent">
          <div class="k-top"><span>总登记人数</span><span class="k-ico"><Icon name="users" /></span></div>
          <div class="k-val">{{ stats?.total ?? 0 }}</div>
          <div class="k-foot">已完成授位 {{ stats?.done ?? 0 }}</div>
        </div>
      </div>

      <div class="grid checkin-layout">
        <div class="col checkin-workbench">
          <div v-if="success" class="card pad" style="border-color: var(--green-soft); background: linear-gradient(160deg, #eef7f0, #f7fbf8)">
            <div class="row" style="gap: 12px; align-items: center">
              <span style="width: 44px; height: 44px; border-radius: 50%; background: var(--green); color: #fff; display: grid; place-items: center"><Icon name="check" /></span>
              <div class="grow">
                <div class="fw6" style="font-size: 16px">签到成功</div>
                <div class="fs12 muted">{{ success.name }} · {{ success.code }} · {{ success.at }}<span v-if="success.autoQueued"> · 已自动入队</span></div>
              </div>
              <button class="btn sm ghost" @click="success = null">继续</button>
            </div>
          </div>

          <div class="card pad" style="border-color: var(--gold-soft); box-shadow: 0 18px 40px -26px rgba(178, 138, 75, 0.6)">
            <div class="sec-head"><div><div class="sec-title" style="font-size: 16px">当前核对</div><div class="sec-sub">请确认身份后放行</div></div><span class="pill gold">待确认</span></div>
            <template v-if="current">
              <div class="verify-head" style="padding: 6px 0 4px">
                <span class="avatar ring" :class="avatarClass(current.name)" style="--av: 60px">{{ initials(current.name) }}</span>
                <div>
                  <b style="font-size: 22px">{{ current.name }}</b>
                  <span>{{ current.college }} · {{ current.program || '—' }}</span>
                  <div class="row mt8" style="gap: 6px">
                    <span class="pill green"><span class="dot"></span>名册有效</span>
                    <span class="pill" :class="current.checkedIn ? 'amber' : 'gray'">{{ current.checkedIn ? '已签到' : '未签到' }}</span>
                  </div>
                </div>
              </div>
              <div class="verify-grid mt16">
                <div class="vg"><label>公开编号</label><b>{{ current.code }}</b></div>
                <div class="vg"><label>座位号</label><b>{{ current.seatNo }}</b></div>
                <div class="vg"><label>学院</label><b>{{ current.college }}</b></div>
                <div class="vg"><label>签到轮次</label><b>第 {{ current.checkinRound || 1 }} 轮</b></div>
              </div>
              <div class="entry-card mt16" style="background: var(--accent-soft); border-color: var(--accent-soft); display: flex; gap: 10px; align-items: flex-start">
                <Icon name="warn" style="color: var(--gold-ink); flex: 0 0 18px; margin-top: 1px" />
                <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">确认后写入签到记录并进入审计日志。同一二维码 <b>不可重复签到</b>。</div>
              </div>
              <div class="row mt16" style="gap: 10px">
                <button class="btn ghost" style="flex: 0 0 100px; height: 48px" @click="reset">取消</button>
                <button class="btn gold grow" style="height: 48px; font-size: 15px" :disabled="confirming" @click="confirmCheckin">
                  <Icon name="checkCircle" />{{ confirming ? '提交中…' : '确认签到' }}
                </button>
              </div>
            </template>
            <div v-else class="tc muted" style="padding: 34px 10px">
              <Icon name="scan" style="width: 34px; height: 34px; opacity: 0.5" />
              <p class="fs13 mt12">请扫描二维码或输入编号查询参与者</p>
            </div>
          </div>

          <div v-if="conflict" class="card pad" style="border-color: var(--red-soft)">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">核对异常</div><span class="pill red">{{ conflict.code }}</span></div>
            <p class="fs13" style="color: var(--red-ink)">{{ conflict.message }}</p>
            <template v-if="conflict.code === 'ALREADY_CHECKED_IN' && current">
              <div class="field mt12"><label>重扫许可编号</label><input v-model="reentryRequestId" class="input mono" placeholder="粘贴管理员批准后的 requestId" /></div>
              <button class="btn gold block mt12" :disabled="confirming || !reentryRequestId.trim()" @click="confirmCheckin">
                <Icon name="checkCircle" />{{ confirming ? '提交中…' : '凭许可重做签到' }}
              </button>
            </template>
            <div class="row mt12" style="gap: 8px">
              <button class="btn sm ghost" @click="conflict = null">关闭</button>
              <router-link v-if="canAccessNav('approvals', eventId)" class="btn sm soft" :to="`/events/${eventId}/approvals`">前往重扫审批</router-link>
            </div>
          </div>

          <div class="card" style="background: linear-gradient(150deg, var(--dark-bar), var(--dark-bar)); color: var(--dark-text); border: 0; padding: 22px; position: relative; overflow: hidden">
            <div style="position: absolute; inset: 0; background: radial-gradient(420px 260px at 85% 0%, rgba(170, 186, 241, 0.22), transparent 60%)"></div>
            <div class="between" style="position: relative">
              <div>
                <div class="fw6" style="font-size: 15px; font-family: var(--serif); letter-spacing: 1px">二维码取景</div>
                <div class="fs12" style="color: var(--dark-muted)">对准参与者的毕业典礼签到码，自动识别</div>
              </div>
              <span class="pill" style="background: rgba(111, 207, 151, 0.16); color: #8fe3af"><span class="dot"></span>{{ scanNotice || '扫码 / 手输' }}</span>
            </div>
            <CameraScanner :class="{ 'workspace-scan-conflict': conflict?.code === 'ALREADY_CHECKED_IN' }" @detected="onDetected" @error="onScannerError">
                <QrStageCanvas class="workspace-scan-scene" :progress="success ? 1.35 : 0" :pulse="checkinPulse" label="扫码签到；开启摄像头后显示实时画面" />
              </CameraScanner>
            <div class="row" style="gap: 10px; margin-top: 16px; position: relative">
              <div class="input-ico grow" style="background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); border-radius: 10px">
                <Icon name="edit" style="color: var(--dark-muted)" />
                <input v-model="query" class="input" placeholder="输入公开编号 / 姓名，如 A-014 或 G2024-0001" style="background: transparent; border: 0; color: var(--dark-text); height: 46px" @keyup.enter="lookup()" />
              </div>
              <button class="btn gold" style="height: 46px" :disabled="looking" @click="lookup()"><Icon name="search" />{{ looking ? '查询中…' : '查询' }}</button>
            </div>
            <div class="fs12" style="position: relative; margin-top: 10px; color: var(--dark-muted)">摄像头不可用或识别失败时，可直接手动输入编号完成查询与签到。</div>
          </div>
        </div>

        <div class="card pad checkin-recent">
          <div class="sec-head"><div><div class="sec-title" style="font-size: 16px">最近签到记录</div><div class="sec-sub">ENTRY #1 · 本机会话</div></div><span class="fs12 muted">共 {{ recent.length }} 条</span></div>
          <div class="table-wrap">
            <table class="tbl tight">
              <thead><tr><th>时间</th><th>参与者</th><th>编号</th><th>结果</th></tr></thead>
              <tbody>
                <tr v-for="(r, i) in recent" :key="i">
                  <td class="num">{{ r.time }}</td>
                  <td><div class="name-cell"><span class="avatar" :class="avatarClass(r.name)" style="--av: 32px">{{ initials(r.name) }}</span><span class="nm">{{ r.name }}</span></div></td>
                  <td class="num">{{ r.code }}</td>
                  <td><span class="pill" :class="r.ok ? 'green' : 'amber'">{{ r.ok ? '签到成功' : '已签到 · 重复' }}</span></td>
                </tr>
                <tr v-if="!recent.length"><td colspan="4" class="tc muted" style="padding: 24px">暂无签到记录</td></tr>
              </tbody>
            </table>
          </div>
        </div>
      </div>
    </main>
  </AppShell>
</template>

<style scoped>
.checkin-layout {
  grid-template-columns: minmax(0, 1.15fr) minmax(0, 1fr);
  align-items: stretch;
}
.checkin-workbench {
  gap: 18px;
}
.checkin-recent {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}
.checkin-recent .sec-head {
  flex-shrink: 0;
}
.checkin-recent .table-wrap {
  flex: 1;
  min-height: 0;
  overflow: auto;
  contain: size;
}
.checkin-recent thead {
  position: sticky;
  top: 0;
  z-index: 1;
  background: var(--paper);
}
@media (max-width: 900px) {
  .checkin-layout {
    grid-template-columns: minmax(0, 1fr);
  }
  .checkin-recent .table-wrap {
    flex: auto;
    max-height: 480px;
    contain: none;
  }
}
</style>
