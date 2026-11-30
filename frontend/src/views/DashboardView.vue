<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatCard from '../components/StatCard.vue';
import ChartLine from '../components/ChartLine.vue';
import ChartDonut from '../components/ChartDonut.vue';
import StatusPill from '../components/StatusPill.vue';
import { eventApi } from '../api/client';
import type { StatsOverview } from '../api/types';
import { toastError } from '../composables/toast';
import { authState } from '../stores/auth';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { avatarClass, fmtDate, initials, pct } from '../utils/format';

const overview = ref<StatsOverview | null>(null);
const loading = ref(false);

const selectedEvent = computed(() => {
  const id = eventState.selectedId;
  return findEvent(id) || eventState.list[0];
});

const heroEvent = computed(() => selectedEvent.value);

async function load() {
  syncEventList(authState.events);
  const id = selectedEvent.value?.id;
  if (!id) return;
  loading.value = true;
  try {
    overview.value = await eventApi.overview(id);
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

const s = computed<StatsOverview | null>(() => overview.value);

const series = computed(() => (s.value?.trend?.length ? s.value.trend.map((t) => t.count) : [0, 0]));
const labels = computed(() => (s.value?.trend?.length ? s.value.trend.map((t) => t.hour) : []));

const donutSegments = computed(() => [
  { value: s.value?.done ?? 0, color: '#3B5878' },
  { value: s.value?.waiting ?? 0, color: '#C9A463' },
  { value: s.value?.onStage ?? 0, color: '#4F7A5C' },
  { value: s.value?.notCheckedIn ?? 0, color: '#DCC188' },
]);

const recent = computed(() => s.value?.recent ?? []);
const total = computed(() => s.value?.total ?? 0);
const checkinRate = computed(() => s.value?.checkinRate ?? pct(s.value?.checkedIn ?? 0, total.value));

const queueDemo = [
  { name: '张明远', college: '计算机学院 · 硕士', code: 'A-014', seat: 'A-01-14', status: 'ON_STAGE' },
  { name: '李思远', college: '软件工程学院 · 学士', code: 'B-032', seat: 'B-02-08', status: 'WAITING' },
  { name: '王雅琴', college: '外国语学院 · 学士', code: 'C-008', seat: 'C-01-08', status: 'WAITING' },
  { name: '陈可欣', college: '设计学院 · 学士', code: 'A-077', seat: 'A-04-07', status: 'WAITING' },
];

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
          <router-link class="btn primary" to="/events"><Icon name="plus" />管理活动</router-link>
        </div>
      </div>

      <div v-if="!heroEvent" class="card pad tc" style="padding: 48px">
        <Icon name="calendar" cls="ic" size="34" />
        <h3 style="margin-top: 12px">尚未选择活动</h3>
        <p class="muted mt4">请先在左侧选择或创建一个活动，再查看数据看板。</p>
        <router-link class="btn primary mt16" to="/events">前往活动管理</router-link>
      </div>

      <template v-else>
        <!-- hero -->
        <section
          class="card"
          style="border: 0; overflow: hidden; position: relative; background: linear-gradient(120deg, #18304a 0%, #132640 52%, #0e1e33 100%); color: #ede3ce; margin-bottom: 18px"
        >
          <div
            style="position: absolute; inset: 0; pointer-events: none; background: radial-gradient(560px 320px at 88% -20%, rgba(201, 164, 99, 0.3), transparent 62%), radial-gradient(420px 300px at 4% 130%, rgba(96, 126, 160, 0.28), transparent 60%)"
          ></div>
          <div style="position: relative; display: grid; grid-template-columns: 1.5fr 0.9fr; gap: 24px; padding: 28px 32px" class="hero-grid">
            <div>
              <div style="display: flex; align-items: center; gap: 10px">
                <StatusPill :status="heroEvent.status" />
                <span style="font-size: 12px; letter-spacing: 2px; color: #93a7bd">
                  {{ fmtDate(heroEvent.startsAt) }} — {{ fmtDate(heroEvent.endsAt) }}
                </span>
              </div>
              <h2 class="serif" style="font-size: 31px; letter-spacing: 2px; margin-top: 14px; color: #f5ecd8">
                {{ heroEvent.name }}
              </h2>
              <div style="display: flex; align-items: center; gap: 18px; margin-top: 12px; font-size: 12.5px; color: #a9b9ca; flex-wrap: wrap">
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="location" size="14" />{{ heroEvent.venue }}</span>
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="users" size="14" />{{ heroEvent.stats?.total ?? total }} 位毕业生</span>
                <span style="display: inline-flex; align-items: center; gap: 6px; white-space: nowrap"><Icon name="flag" size="14" />{{ heroEvent.code }}</span>
              </div>
              <div style="margin-top: 22px; max-width: 520px">
                <div style="display: flex; justify-content: space-between; font-size: 12px; color: #a9b9ca; margin-bottom: 7px">
                  <span>签到进度</span>
                  <span><b style="color: #eedfc0; font-weight: 600">{{ s?.checkedIn ?? 0 }}</b> / {{ total }} · {{ checkinRate }}%</span>
                </div>
                <div class="progress" style="background: rgba(255, 255, 255, 0.12)"><i :style="{ width: checkinRate + '%' }"></i></div>
              </div>
            </div>
            <div style="display: flex; flex-direction: column; justify-content: center; gap: 14px; border-left: 1px solid rgba(255, 255, 255, 0.12); padding-left: 26px">
              <div style="display: flex; gap: 26px">
                <div>
                  <div class="serif" style="font-size: 38px; color: #f3e8ce; line-height: 1">{{ s?.checkedIn ?? 0 }}</div>
                  <div style="font-size: 11.5px; color: #8fa3ba; margin-top: 5px; letter-spacing: 1px">已签到</div>
                </div>
                <div>
                  <div class="serif" style="font-size: 38px; color: #e0c488; line-height: 1">{{ s?.done ?? 0 }}</div>
                  <div style="font-size: 11.5px; color: #8fa3ba; margin-top: 5px; letter-spacing: 1px">已完成授位</div>
                </div>
              </div>
              <div style="display: flex; gap: 10px; margin-top: 4px">
                <router-link class="btn gold sm" :to="`/events/${heroEvent.code}/checkin`"><Icon name="scan" />前往签到台</router-link>
                <router-link class="btn ghost sm" :to="`/events/${heroEvent.code}/stage`" style="background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); color: #e7dcc6"><Icon name="mic" />舞台控制台</router-link>
              </div>
            </div>
          </div>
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
              <div class="lg"><i style="background: #c9a463"></i>候场等待<b>{{ s?.waiting ?? 0 }}</b></div>
              <div class="lg"><i style="background: #4f7a5c"></i>舞台上<b>{{ s?.onStage ?? 0 }}</b></div>
              <div class="lg"><i style="background: #dcc188"></i>未签到<b>{{ s?.notCheckedIn ?? 0 }}</b></div>
            </div>
          </div>
        </div>

        <!-- queue + feed -->
        <div class="grid g3" style="grid-template-columns: 1.7fr 1fr">
          <div class="card pad">
            <div class="sec-head">
              <div><div class="sec-title">舞台候场队列 <span class="demo-tag">演示数据</span></div><div class="sec-sub">实时同步 · 下一批上场的毕业生</div></div>
              <router-link class="link-more" :to="`/events/${heroEvent.code}/stage`">舞台控制台<Icon name="right" /></router-link>
            </div>
            <div class="table-wrap">
              <table class="tbl tight">
                <thead><tr><th>#</th><th>毕业生</th><th>公开编号</th><th>座位</th><th>状态</th><th style="text-align: right">操作</th></tr></thead>
                <tbody>
                  <tr v-for="(q, i) in queueDemo" :key="q.code">
                    <td class="idx">{{ String(i + 1).padStart(2, '0') }}</td>
                    <td>
                      <div class="name-cell">
                        <span class="avatar" :class="avatarClass(q.name)">{{ initials(q.name) }}</span>
                        <div><div class="nm">{{ q.name }}</div><div class="sub">{{ q.college }}</div></div>
                      </div>
                    </td>
                    <td class="num">{{ q.code }}</td>
                    <td class="num">{{ q.seat }}</td>
                    <td><StatusPill :status="q.status" /></td>
                    <td><div class="row-actions"><button class="btn sm ghost">查看</button></div></td>
                  </tr>
                </tbody>
              </table>
            </div>
          </div>

          <div class="col" style="gap: 18px">
            <div class="card pad">
              <div class="sec-head">
                <div><div class="sec-title">实时动态</div><div class="sec-sub">最近操作</div></div>
                <router-link class="link-more" :to="`/events/${heroEvent.code}/audit`">全部<Icon name="right" /></router-link>
              </div>
              <div class="feed">
                <div v-for="(r, i) in recent" :key="i" class="feed-item">
                  <span class="avatar" :class="avatarClass(r.actorName)">{{ initials(r.actorName) }}</span>
                  <div class="f-body"><b>{{ r.actorName }}</b> {{ r.action }}<p>{{ r.participantName }} · {{ r.outcome }}</p></div>
                  <div class="f-time">{{ r.createdAt ? fmtDate(r.createdAt) : '' }}</div>
                </div>
                <div v-if="!recent.length" class="tc muted fs13" style="padding: 18px">暂无动态</div>
              </div>
            </div>
            <div class="card pad" style="background: linear-gradient(160deg, #fbf3e1, #f4ebd9); border-color: var(--gold-soft)">
              <div class="row" style="gap: 12px; align-items: flex-start">
                <span class="k-ico" style="width: 38px; height: 38px; border-radius: 11px; background: #fff; color: var(--gold-ink); display: grid; place-items: center; flex: 0 0 38px"><Icon name="shield" /></span>
                <div class="grow">
                  <div class="fw6" style="font-size: 14px">重扫申请待审批</div>
                  <div class="fs12 muted mt4">需管理员确认后，现场方可对原码重新放行。</div>
                  <router-link class="btn sm gold mt12" :to="`/events/${heroEvent.code}/approvals`">前往审批<Icon name="right" /></router-link>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>
    </main>
  </AppShell>
</template>

<style scoped>
.demo-tag {
  font-size: 10px;
  font-weight: 600;
  color: var(--gold-ink);
  background: var(--gold-wash);
  border-radius: 5px;
  padding: 1px 6px;
  margin-left: 6px;
  vertical-align: middle;
  letter-spacing: 0.3px;
}
@media (max-width: 900px) {
  .hero-grid {
    grid-template-columns: 1fr !important;
  }
}
</style>
