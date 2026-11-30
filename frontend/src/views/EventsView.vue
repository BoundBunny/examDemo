<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import { meApi } from '../api/client';
import type { EventSummary } from '../api/types';
import { toastError } from '../composables/toast';
import { authState } from '../stores/auth';
import { eventState, syncEventList } from '../stores/events';
import { avatarClass, fmtDate, initials, pct } from '../utils/format';

const loading = ref(false);
const search = ref('');
const filter = ref('ALL');

const events = computed<EventSummary[]>(() => eventState.list);

const filtered = computed(() =>
  events.value.filter((e) => {
    const matchStatus =
      filter.value === 'ALL' ||
      (filter.value === 'ONGOING' && e.status === 'ONGOING') ||
      (filter.value === 'PREPARING' && e.status === 'PREPARING') ||
      (filter.value === 'ENDED' && e.status === 'ENDED');
    const matchSearch = !search.value || e.name.includes(search.value) || e.code.includes(search.value);
    return matchStatus && matchSearch;
  }),
);

const counts = computed(() => ({
  ALL: events.value.length,
  ONGOING: events.value.filter((e) => e.status === 'ONGOING').length,
  PREPARING: events.value.filter((e) => e.status === 'PREPARING').length,
  ENDED: events.value.filter((e) => e.status === 'ENDED').length,
}));

const featured = computed(() => filtered.value.slice(0, 3));

const heroGradients = [
  'linear-gradient(130deg,#1C3550,#122540 70%,#0E1E33)',
  'linear-gradient(130deg,#7C6A45,#9C8757 60%,#B8A26C)',
  'linear-gradient(130deg,#5E6B72,#78858B 60%,#95A2A6)',
];

function evProgress(e: EventSummary): number {
  return pct(e.stats?.checkedIn ?? 0, e.stats?.total ?? 0);
}

async function load() {
  loading.value = true;
  try {
    const list = await meApi.events();
    authState.events = list;
    syncEventList(list);
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  if (eventState.list.length) syncEventList(authState.events);
  load();
});
</script>

<template>
  <AppShell crumb="工作台 / 活动管理" active-key="events">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Events · 活动管理</div>
          <h2>活动与典礼</h2>
          <p>统筹每一场毕业典礼的建档、授权与现场执行。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost"><Icon name="filter" />筛选</button>
          <button class="btn primary" @click="load"><Icon name="refresh" />刷新</button>
        </div>
      </div>

      <div class="chip-row mb20">
        <button class="chip" :class="{ active: filter === 'ALL' }" @click="filter = 'ALL'">全部活动 <span style="opacity: 0.6">{{ counts.ALL }}</span></button>
        <button class="chip" :class="{ active: filter === 'ONGOING' }" @click="filter = 'ONGOING'">进行中 <span style="opacity: 0.6">{{ counts.ONGOING }}</span></button>
        <button class="chip" :class="{ active: filter === 'PREPARING' }" @click="filter = 'PREPARING'">筹备中 <span style="opacity: 0.6">{{ counts.PREPARING }}</span></button>
        <button class="chip" :class="{ active: filter === 'ENDED' }" @click="filter = 'ENDED'">已结束 <span style="opacity: 0.6">{{ counts.ENDED }}</span></button>
        <div class="grow"></div>
        <div class="searchbox" style="width: 260px; box-shadow: none">
          <Icon name="search" />
          <input v-model="search" placeholder="搜索活动名称…" />
        </div>
      </div>

      <div v-if="loading" class="card pad tc" style="padding: 40px"><span class="muted">加载中…</span></div>

      <div v-else class="grid g3 mb24">
        <router-link
          v-for="(e, i) in featured"
          :key="e.id"
          class="card hover"
          :to="`/events/${e.code}`"
          style="overflow: hidden; display: block"
        >
          <div :style="{ height: '154px', position: 'relative', background: heroGradients[i % 3], overflow: 'hidden' }">
            <div style="position: absolute; inset: 0; background: radial-gradient(320px 200px at 80% -10%, rgba(201, 164, 99, 0.3), transparent 60%)"></div>
            <div style="position: absolute; top: 16px; left: 16px; background: rgba(255, 255, 255, 0.14); border: 1px solid rgba(255, 255, 255, 0.22); border-radius: 12px; padding: 8px 12px; text-align: center">
              <div class="serif" style="font-size: 22px; color: #f4ead4; line-height: 1">{{ fmtDate(e.startsAt).slice(8, 10) || '—' }}</div>
              <div style="font-size: 10px; color: #d9d2c4; letter-spacing: 1px">{{ fmtDate(e.startsAt).slice(0, 7) }}</div>
            </div>
            <span class="pill" style="position: absolute; top: 16px; right: 16px; background: rgba(255, 255, 255, 0.2); color: #fff">{{ e.status === 'ONGOING' ? '进行中' : e.status === 'PREPARING' ? '筹备中' : e.status === 'ENDED' ? '已结束' : e.status }}</span>
            <div style="position: absolute; left: 16px; bottom: 14px; font-family: var(--serif); font-size: 20px; letter-spacing: 2px; color: #f4ead4">{{ e.name }}</div>
          </div>
          <div style="padding: 16px 18px 18px">
            <div class="between mb8"><span class="fs13 ink2">{{ e.venue }}</span><span class="pill gold">{{ e.roleCode || '参与者' }}</span></div>
            <div class="between fs12 muted mb8"><span>签到进度</span><span><b class="ink2">{{ e.stats?.checkedIn ?? 0 }}</b> / {{ e.stats?.total ?? 0 }}</span></div>
            <div class="progress"><i :style="{ width: evProgress(e) + '%' }"></i></div>
            <div class="row mt16" style="gap: 8px">
              <span class="btn sm soft grow"><Icon name="scan" />签到台</span>
              <span class="btn sm ghost grow"><Icon name="mic" />舞台</span>
            </div>
          </div>
        </router-link>
        <div v-if="!featured.length" class="card pad tc muted" style="grid-column: 1 / -1; padding: 40px">暂无活动</div>
      </div>

      <div class="card pad">
        <div class="sec-head">
          <div><div class="sec-title">全部活动</div><div class="sec-sub">共 {{ filtered.length }} 场 · 按时间倒序</div></div>
          <button class="btn ghost sm"><Icon name="download" />导出</button>
        </div>
        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th>活动名称</th><th>日期</th><th>场地</th><th>参与者</th><th>签到进度</th><th>状态</th><th style="text-align: right">操作</th></tr></thead>
            <tbody>
              <tr v-for="e in filtered" :key="e.id">
                <td>
                  <div class="name-cell">
                    <span class="avatar" :class="avatarClass(e.name)" style="border-radius: 11px">{{ initials(e.name) }}</span>
                    <div><div class="nm">{{ e.name }}</div><div class="sub">{{ e.code }} · {{ e.roleCode || '—' }}</div></div>
                  </div>
                </td>
                <td class="num">{{ fmtDate(e.startsAt) }}</td>
                <td>{{ e.venue }}</td>
                <td class="num">{{ e.stats?.total ?? 0 }}</td>
                <td>
                  <div class="row" style="gap: 8px">
                    <div class="progress" style="width: 80px"><i :style="{ width: evProgress(e) + '%' }"></i></div>
                    <span class="fs12 muted">{{ evProgress(e) }}%</span>
                  </div>
                </td>
                <td><StatusPill :status="e.status" /></td>
                <td>
                  <div class="row-actions">
                    <router-link class="btn sm ghost" :to="`/events/${e.code}`">详情</router-link>
                    <router-link class="btn sm ghost" :to="`/events/${e.code}/participants`">名册</router-link>
                  </div>
                </td>
              </tr>
              <tr v-if="!filtered.length"><td colspan="7" class="tc muted" style="padding: 30px">暂无匹配的活动</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </main>
  </AppShell>
</template>
