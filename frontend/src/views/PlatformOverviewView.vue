<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import ChartDonut from '../components/ChartDonut.vue';
import { platformApi } from '../api/client';
import type { PlatformOverview } from '../api/types';
import { toastError } from '../composables/toast';

const loading = ref(true);
const ov = ref<PlatformOverview | null>(null);

const planLabel: Record<string, string> = { ENTERPRISE: '旗舰版', PRO: '专业版', STANDARD: '标准版', BASIC: '基础版', FREE: '免费版' };

const planDistribution = computed(() => {
  const palette: Record<string, string> = { ENTERPRISE: 'var(--accent)', PRO: '#3B5878', STANDARD: '#4E7A66', BASIC: '#9AA7AE', FREE: 'var(--muted-2)' };
  const counts = new Map<string, number>();
  for (const t of ov.value?.byTenant || []) counts.set(t.plan, (counts.get(t.plan) || 0) + 1);
  return Array.from(counts.entries()).map(([plan, count]) => ({
    value: count, color: palette[plan] || '#9AA7AE', label: planLabel[plan] || plan,
  }));
});

const checkInRate = computed(() => {
  const p = ov.value?.participants || 0;
  const c = ov.value?.checkedIn || 0;
  return p ? Math.round((c / p) * 100) : 0;
});

async function load() {
  loading.value = true;
  try { ov.value = await platformApi.overview(); }
  catch (e) { toastError(e); }
  finally { loading.value = false; }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="平台 / 运营看板" active-key="platform-overview">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Platform · Overview</div>
          <h2>运营看板</h2>
          <p>跨租户的全局运营概览：院校规模、活动与参与者分布，以及整体签到进度。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost" @click="load"><Icon name="refresh" />刷新</button>
        </div>
      </div>

      <div class="grid g4">
        <div class="card pad stat-card">
          <div class="fs12 muted">院校租户</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ ov?.tenants ?? '—' }}</div>
          <div class="fs12 muted" style="margin-top: 4px">活跃 {{ ov?.activeTenants ?? 0 }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">活动总数</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ ov?.events ?? '—' }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">参与者</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ ov?.participants ?? '—' }}</div>
          <div class="fs12 muted" style="margin-top: 4px">已签到 {{ ov?.checkedIn ?? 0 }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">整体签到率</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ checkInRate }}%</div>
          <div class="fs12 muted" style="margin-top: 4px">账户 {{ ov?.users ?? 0 }}</div>
        </div>
      </div>

      <div class="grid mt24" style="grid-template-columns: 1.9fr 1fr; align-items: start">
        <div class="card pad">
          <div class="sec-head" style="margin-bottom: 12px">
            <div><div class="sec-title">各院校概览</div><div class="sec-sub">共 {{ ov?.byTenant?.length || 0 }} 个租户</div></div>
          </div>
          <div class="table-wrap">
            <table class="tbl">
              <thead>
                <tr><th>院校</th><th>方案</th><th>活动</th><th>账户</th><th>参与者</th><th>签到</th><th>状态</th></tr>
              </thead>
              <tbody>
                <tr v-for="t in ov?.byTenant || []" :key="t.id">
                  <td>
                    <div class="tname">
                      <span class="tlogo">{{ t.name.slice(0, 1) }}</span>
                      <div><div class="nm">{{ t.name }}</div><div class="sub">{{ t.code }}</div></div>
                    </div>
                  </td>
                  <td class="fs13">{{ planLabel[t.plan] || t.plan }}</td>
                  <td class="fs13">{{ t.eventCount }}</td>
                  <td class="fs13">{{ t.userCount }}</td>
                  <td class="fs13">{{ t.participantCount }}</td>
                  <td class="fs13">{{ t.checkedInCount }} / {{ t.participantCount }}</td>
                  <td><StatusPill :status="t.status" /></td>
                </tr>
                <tr v-if="!loading && !(ov?.byTenant?.length)">
                  <td colspan="7" class="muted" style="text-align: center; padding: 28px">暂无租户</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="card pad">
          <div class="sec-title" style="margin-bottom: 12px">方案分布</div>
          <div style="display: flex; justify-content: center">
            <ChartDonut :segments="planDistribution" :center="String(ov?.tenants ?? 0)" csub="院校" />
          </div>
          <div class="legend" style="margin-top: 12px">
            <div v-for="s in planDistribution" :key="s.label" class="lg">
              <span class="dot" :style="{ background: s.color }"></span>{{ s.label }} · {{ s.value }}
            </div>
          </div>
        </div>
      </div>
    </main>
  </AppShell>
</template>
