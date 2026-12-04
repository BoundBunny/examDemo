<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatCard from '../components/StatCard.vue';
import ChartLine from '../components/ChartLine.vue';
import ChartDonut from '../components/ChartDonut.vue';
import StatusPill from '../components/StatusPill.vue';
import { eventApi, stageApi } from '../api/client';
import type { StageQueueItem, StageState, StatsOverview } from '../api/types';
import { toastError } from '../composables/toast';
import { authState } from '../stores/auth';
import { canAccessNav } from '../utils/permissions';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { avatarClass, fmtDate, initials, pct } from '../utils/format';

const overview = ref<StatsOverview | null>(null);
const loading = ref(false);
const stage = ref<StageState | null>(null);
const queueError = ref(false);

const selectedEvent = computed(() => {
  const id = eventState.selectedId;
  return findEvent(id) || eventState.list[0];
});

const heroEvent = computed(() => selectedEvent.value);
const can = (key: string) => canAccessNav(key, selectedEvent.value?.id);

let loadGeneration = 0;
async function load() {
  const generation = ++loadGeneration;
  syncEventList(authState.events);
  const id = selectedEvent.value?.id;
  if (!id) { loading.value = false; overview.value = null; stage.value = null; return; }
  loading.value = true;
  queueError.value = false;
  const [statsResult, stageResult] = await Promise.allSettled([
    eventApi.overview(id), stageApi.current(id),
  ]);
  if (generation !== loadGeneration) return;
  if (statsResult.status === 'fulfilled') overview.value = statsResult.value;
  else toastError(statsResult.reason);
  if (stageResult.status === 'fulfilled') stage.value = stageResult.value;
  else { stage.value = null; queueError.value = true; toastError(stageResult.reason); }
  loading.value = false;
}

const s = computed<StatsOverview | null>(() => overview.value);

const series = computed(() => (s.value?.trend?.length ? s.value.trend.map((t) => t.count) : [0, 0]));
const labels = computed(() => (s.value?.trend?.length ? s.value.trend.map((t) => t.hour) : []));

const donutSegments = computed(() => [
  { value: s.value?.done ?? 0, color: '#3B5878' },
  { value: s.value?.waiting ?? 0, color: 'var(--accent)' },
  { value: s.value?.onStage ?? 0, color: '#4F7A5C' },
  { value: s.value?.notCheckedIn ?? 0, color: 'var(--gold-soft)' },
]);

const recent = computed(() => s.value?.recent ?? []);
const total = computed(() => s.value?.total ?? 0);
const checkinRate = computed(() => s.value?.checkinRate ?? pct(s.value?.checkedIn ?? 0, total.value));

const ceremonyProgress = computed(() => {
  if (!total.value || !s.value) return 0;
  const checkin = Math.min(1, s.value.checkedIn / total.value);
  const ceremony = Math.min(1, (s.value.done + s.value.onStage * .5) / total.value);
  return Math.min(3, checkin + ceremony * 2);
});
watch(() => selectedEvent.value?.id, () => { overview.value = null; stage.value = null; void load(); });

const queue = computed<StageQueueItem[]>(() => {
  const snapshot = stage.value;
  if (!snapshot) return [];
  const waiting = snapshot.preview.filter(q => q.participantId !== snapshot.current?.participantId);
  return snapshot.current
    ? [{ ...snapshot.current, status: 'ON_STAGE' }, ...waiting]
    : waiting;
});

onMounted(load);
</script>

<template>
  <AppShell crumb="工作台 / 数据看板" active-key="dashboard">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Dashboard · 运营总览</div>
          <h2>毕业典礼运营看板</h2>
          <p>聚合签到、候场与舞台进度，实时掌握整场典礼的每一个环节。</p>
        </div>
        <div class="head-actions">
          <div class="chip-row">
            <button class="chip active">今日</button>
            <button class="chip">本周</button>
            <button class="chip">本月</button>
          </div>
          <button class="btn ghost" @click="load"><Icon name="refresh" />刷新</button>
          <router-link v-if="can('events')" class="btn primary" to="/events"><Icon name="plus" />管理活动</router-link>
        </div>
      </div>

      <div v-if="!heroEvent" class="card pad tc" style="padding: 48px">
        <Icon name="calendar" cls="ic" size="34" />
        <h3 style="margin-top: 12px">尚未选择活动</h3>
        <p class="muted mt4">{{ can('events') ? '请先在导航菜单中选择或创建一个活动，再查看数据看板。' : '请在个人菜单中选择活动；如未分配活动，请联系院校管理员。' }}</p>
        <router-link v-if="can('events')" class="btn primary mt16" to="/events">前往活动管理</router-link>
      </div>

      <template v-else>
        <!-- hero -->
        <section
          class="card"
          style="border: 0; overflow: hidden; position: relative; background: linear-gradient(120deg, var(--dark-stage) 0%, var(--dark-stage) 52%, var(--dark-bar) 100%); color: var(--dark-text); margin-bottom: 18px"
        >
          <div
            style="position: absolute; inset: 0; pointer-events: none; background: radial-gradient(560px 320px at 88% -20%, rgba(126, 144, 218, 0.19), transparent 62%), radial-gradient(420px 300px at 4% 130%, rgba(96, 126, 160, 0.28), transparent 60%)"
          ></div>
          <div style="position: relative; display: grid; grid-template-columns: 1.5fr 0.9fr; gap: 24px; padding: 28px 32px" class="hero-grid">
            <div>
              <div style="display: flex; align-items: center; gap: 10px">
                <StatusPill :status="heroEvent.status" />
                <span style="font-size: 12px; letter-spacing: 2px; color: var(--dark-muted)">
                  {{ fmtDate(heroEvent.startsAt) }} — {{ fmtDate(heroEvent.endsAt) }}
                </span>
              </div>
              <h2 class="serif" style="font-size: 31px; letter-spacing: 2px; margin-top: 14px; color: var(--dark-text)">
                {{ heroEvent.name }}
              </h2>
              <div style="display: flex; align-items: center; gap: 18px; margin-top: 12px; font-size: 12.5px; color: var(--dark-muted); flex-wrap: wrap">
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="location" size="14" />{{ heroEvent.venue }}</span>
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="users" size="14" />{{ heroEvent.stats?.total ?? total }} 位毕业生</span>
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="flag" size="14" />{{ heroEvent.code }}</span>
              </div>
              <div style="margin-top: 22px; max-width: 520px">
                <div style="display: flex; justify-content: space-between; font-size: 12px; color: var(--dark-muted); margin-bottom: 7px">
                  <span>签到进度</span>
                  <span><b style="color: var(--dark-text); font-weight: 600">{{ s?.checkedIn ?? 0 }}</b> / {{ total }} · {{ checkinRate }}%</span>
                </div>
                <div class="progress" style="background: rgba(255, 255, 255, 0.12)"><i :style="{ width: checkinRate + '%' }"></i></div>
              </div>
            </div>
            <div class="dashboard-summary" style="display: flex; flex-direction: column; justify-content: center; gap: 14px; border-left: 1px solid rgba(255, 255, 255, 0.12); padding-left: 26px">
              <div style="display: flex; gap: 26px">
                <div>
                  <div class="serif" style="font-size: 38px; color: var(--dark-text); line-height: 1">{{ s?.checkedIn ?? 0 }}</div>
                  <div style="font-size: 11.5px; color: var(--dark-muted); margin-top: 5px; letter-spacing: 1px">已签到</div>
                </div>
                <div>
                  <div class="serif" style="font-size: 38px; color: var(--accent); line-height: 1">{{ s?.done ?? 0 }}</div>
                  <div style="font-size: 11.5px; color: var(--dark-muted); margin-top: 5px; letter-spacing: 1px">已完成授位</div>
                </div>
              </div>
              <div style="display: flex; gap: 10px; margin-top: 4px">
                <router-link v-if="can('checkin')" class="btn gold sm" :to="`/events/${heroEvent.code}/checkin`"><Icon name="scan" />前往签到台</router-link>
                <router-link v-if="can('stage')" class="btn ghost sm" :to="`/events/${heroEvent.code}/stage`" style="background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); color: var(--line)"><Icon name="mic" />舞台控制台</router-link>
              </div>
            </div>
          </div>
        </section>

        <section class="card workspace-scene-card mb20" aria-label="典礼流程可视化">
          <div class="scene-heading"><div><h3>从入场到授位</h3><p>跟随当前活动的真实签到与授位进度</p></div><span class="fs12">{{ total ? Math.round(ceremonyProgress / 3 * 100) : 0 }}%</span></div>
          <QrStageCanvas :progress="ceremonyProgress" :mode="s?.onStage ? 1 : 0" label="签到二维码逐渐展开为手机和授位舞台" />
          <div class="workspace-state-steps"><span><b>{{ s?.checkedIn ?? 0 }}</b>签到入场</span><span><b>{{ s?.waiting ?? 0 }}</b>候场队列</span><span><b>{{ s?.done ?? 0 }}</b>完成授位</span></div>
        </section>

        <!-- KPI -->
        <div class="kpi-grid mb20">
          <StatCard label="总登记人数" :value="total" icon="users" :foot="`${s?.notCheckedIn ?? 0} 人尚未签到`" />
          <StatCard label="已签到人数" :value="s?.checkedIn ?? 0" icon="checkCircle" accent :foot="`${checkinRate}% 签到率`" />
          <StatCard label="未签到人数" :value="s?.notCheckedIn ?? 0" icon="clock" :foot="`分母 ${total} · 现场补扫中`" />
          <StatCard label="等候上台人数" :value="s?.waiting ?? 0" icon="list" foot="舞台候场队列" />
          <StatCard label="正在上台人数" :value="s?.onStage ?? 0" icon="mic" foot="同时仅一人" />
          <StatCard label="已完成上台" :value="s?.done ?? 0" icon="trophy" foot="本轮已授位" />
        </div>

        <!-- charts -->
        <div class="grid g3 mb20" style="grid-template-columns: 1.7fr 1fr">
          <div class="card pad">
            <div class="sec-head">
              <div><div class="sec-title">签到趋势</div><div class="sec-sub">按小时统计的有效签到人数</div></div>
              <div class="chip-row"><button class="chip active">今日</button><button class="chip">近 7 天</button></div>
            </div>
            <ChartLine :series="series" :labels="labels" :height="240" />
            <div class="row mt16" style="gap: 24px; padding-top: 14px; border-top: 1px dashed var(--line-2)">
              <div><div class="fs12 muted">签到峰值</div><div class="serif fw6" style="font-size: 18px">{{ labels.length ? `${labels[labels.length - 1]}` : '—' }}</div></div>
              <div><div class="fs12 muted">平均签到耗时</div><div class="serif fw6" style="font-size: 18px">3.8 秒 / 人</div></div>
              <div><div class="fs12 muted">签到率</div><div class="serif fw6" style="font-size: 18px">{{ checkinRate }}%</div></div>
            </div>
          </div>
          <div class="card pad">
            <div class="sec-head"><div><div class="sec-title">舞台状态分布</div><div class="sec-sub">当前轮次构成</div></div></div>
            <div class="donut-wrap" style="justify-content: center">
              <ChartDonut :segments="donutSegments" :center="String(total)" csub="参与者" />
            </div>
            <div class="legend" style="margin-top: 18px">
              <div class="lg"><i style="background: #3b5878"></i>已完成授位<b>{{ s?.done ?? 0 }}</b></div>
              <div class="lg"><i style="background: var(--accent)"></i>候场等待<b>{{ s?.waiting ?? 0 }}</b></div>
              <div class="lg"><i style="background: #4f7a5c"></i>舞台上<b>{{ s?.onStage ?? 0 }}</b></div>
              <div class="lg"><i style="background: var(--gold-soft)"></i>未签到<b>{{ s?.notCheckedIn ?? 0 }}</b></div>
            </div>
          </div>
        </div>

        <!-- queue + feed -->
        <div class="grid g3 dashboard-live-grid" style="grid-template-columns: 1.7fr 1fr">
          <div class="card pad dashboard-live-card dashboard-queue">
            <div class="sec-head">
              <div><div class="sec-title">舞台候场队列</div><div class="sec-sub">实时同步 · 下一批上场的毕业生</div></div>
              <router-link v-if="can('stage')" class="link-more" :to="`/events/${heroEvent.code}/stage`">舞台控制台<Icon name="right" /></router-link>
            </div>
            <div class="table-wrap dashboard-live-content">
              <table class="tbl tight">
                <thead><tr><th>#</th><th>毕业生</th><th>公开编号</th><th>学位 / 项目</th><th>状态</th><th style="text-align: right">操作</th></tr></thead>
                <tbody>
                  <tr v-if="loading"><td colspan="6" class="tc muted" style="padding: 32px">加载中…</td></tr>
                  <tr v-else-if="queueError"><td colspan="6" class="tc muted" style="padding: 32px">队列加载失败，请点击刷新重试</td></tr>
                  <template v-else>
                    <tr v-for="(q, i) in queue" :key="q.queueItemId">
                      <td class="idx">{{ String(i + 1).padStart(2, '0') }}</td>
                      <td>
                        <router-link class="name-cell queue-person" :to="`/events/${heroEvent.code}/participants/${q.participantId}`">
                          <span class="avatar" :class="avatarClass(q.name)">{{ initials(q.name) }}</span>
                          <div><div class="nm">{{ q.name }}</div><div class="sub">{{ q.college }}</div></div>
                        </router-link>
                      </td>
                      <td class="num">{{ q.code }}</td>
                      <td>{{ q.program || '—' }}</td>
                      <td><StatusPill :status="q.status" /></td>
                      <td><div class="row-actions"><router-link class="btn sm ghost" :to="`/events/${heroEvent.code}/participants/${q.participantId}`">查看</router-link></div></td>
                    </tr>
                    <tr v-if="!queue.length"><td colspan="6" class="tc muted" style="padding: 32px">暂无候场参与者</td></tr>
                  </template>
                </tbody>
              </table>
            </div>
          </div>

          <div class="card pad dashboard-live-card dashboard-activity">
            <div class="sec-head">
              <div><div class="sec-title">实时动态</div><div class="sec-sub">最近操作</div></div>
              <router-link v-if="can('audit')" class="link-more" :to="`/events/${heroEvent.code}/audit`">全部<Icon name="right" /></router-link>
            </div>
            <div class="feed dashboard-live-content">
              <div v-for="(r, i) in recent" :key="i" class="feed-item">
                <span class="avatar" :class="avatarClass(r.actorName)">{{ initials(r.actorName) }}</span>
                <div class="f-body"><b>{{ r.actorName }}</b> {{ r.action }}<p>{{ r.participantName }} · {{ r.outcome }}</p></div>
                <div class="f-time">{{ r.createdAt ? fmtDate(r.createdAt) : '' }}</div>
              </div>
              <div v-if="!recent.length" class="tc muted fs13" style="padding: 18px">暂无动态</div>
            </div>
          </div>
        </div>
      </template>
    </main>
  </AppShell>
</template>

<style scoped>
.dashboard-live-card {
  display: flex;
  flex-direction: column;
  height: 420px;
}
.dashboard-live-card > .sec-head { flex-shrink: 0; }
.dashboard-live-content { flex: 1; min-height: 0; overflow: auto; }
.queue-person { color: inherit; text-decoration: none; border-radius: 8px; }
.queue-person:hover .nm { color: var(--accent); }
.queue-person:focus-visible { outline: 2px solid var(--accent); outline-offset: 4px; }
@media (max-width: 900px) {
  .hero-grid {
    grid-template-columns: 1fr !important;
  }
}
</style>
