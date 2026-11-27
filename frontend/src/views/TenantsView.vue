<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import ChartDonut from '../components/ChartDonut.vue';
import { tenantApi } from '../api/client';
import type { Tenant } from '../api/types';
import { toastError } from '../composables/toast';
import { fmtDate } from '../utils/format';

const tenants = ref<Tenant[]>([]);
const loading = ref(true);
const search = ref('');

const planTone: Record<string, string> = { ENTERPRISE: 'gold', PRO: 'navy', BASIC: 'gray', FREE: 'gray' };
const planLabel: Record<string, string> = { ENTERPRISE: '旗舰版', PRO: '专业版', BASIC: '基础版', FREE: '免费版' };

const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  if (!q) return tenants.value;
  return tenants.value.filter((t) => t.name.toLowerCase().includes(q) || t.code.toLowerCase().includes(q));
});

const stats = computed(() => {
  const total = tenants.value.length;
  const active = tenants.value.filter((t) => t.status === 'ACTIVE').length;
  const events = tenants.value.reduce((s, t) => s + (t.eventCount || 0), 0);
  const users = tenants.value.reduce((s, t) => s + (t.userCount || 0), 0);
  return { total, active, events, users };
});

const planDistribution = computed(() => {
  const palette: Record<string, string> = { ENTERPRISE: '#C9A463', PRO: '#3B5878', BASIC: '#9AA7AE', FREE: '#C7C1B5' };
  const counts = new Map<string, number>();
  for (const t of tenants.value) counts.set(t.plan, (counts.get(t.plan) || 0) + 1);
  return Array.from(counts.entries()).map(([plan, count]) => ({
    value: count,
    color: palette[plan] || '#9AA7AE',
    label: planLabel[plan] || plan,
  }));
});

async function load() {
  loading.value = true;
  try {
    tenants.value = await tenantApi.list();
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="平台 / 租户管理" active-key="tenants">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Platform · 租户管理</div>
          <h2>租户管理</h2>
          <p>查看与管理平台上的全部院校租户及其使用情况。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost"><Icon name="shield" />平台审计</button>
          <button class="btn gold"><Icon name="plus" />新建租户</button>
        </div>
      </div>

      <div class="grid g4">
        <div class="card pad stat-card">
          <div class="fs12 muted">租户总数</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.total }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">活跃租户</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.active }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">活动总数</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.events }}</div>
        </div>
        <div class="card pad stat-card">
          <div class="fs12 muted">参与者总数</div>
          <div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.users }}</div>
        </div>
      </div>

      <div class="grid mt24" style="grid-template-columns: 1.9fr 1fr; align-items: start">
        <div class="card pad">
          <div class="sec-head" style="margin-bottom: 12px">
            <div><div class="sec-title">租户列表</div><div class="sec-sub">共 {{ tenants.length }} 个租户</div></div>
            <div class="searchbox" style="width: 230px"><Icon name="search" /><input v-model="search" placeholder="搜索租户…" /></div>
          </div>
          <div class="table-wrap">
            <table class="tbl">
              <thead>
                <tr><th>租户</th><th>方案</th><th>活动</th><th>用户</th><th>有效期</th><th>状态</th></tr>
              </thead>
              <tbody>
                <tr v-for="t in filtered" :key="t.id">
                  <td>
                    <div class="tname">
                      <span class="tlogo">{{ t.name.slice(0, 1) }}</span>
                      <div><div class="nm">{{ t.name }}</div><div class="sub">{{ t.code }} · {{ t.contactName }}</div></div>
                    </div>
                  </td>
                  <td><span class="pill" :class="planTone[t.plan] || 'gray'">{{ planLabel[t.plan] || t.plan }}</span></td>
                  <td class="num">{{ t.eventCount }}</td>
                  <td class="num">{{ t.userCount }}</td>
                  <td class="fs13 muted">{{ fmtDate(t.expiresAt) }}</td>
                  <td><StatusPill :status="t.status" /></td>
                </tr>
                <tr v-if="!filtered.length">
                  <td colspan="6" class="fs13 muted" style="text-align: center; padding: 36px 0">{{ loading ? '加载中…' : '暂无租户数据' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 8px"><div class="sec-title">方案分布</div></div>
            <ChartDonut :segments="planDistribution" :center="String(stats.total)" csub="租户" />
            <div class="legend" style="margin-top: 8px">
              <div v-for="s in planDistribution" :key="s.label" class="lg">
                <span class="dot" :style="{ background: s.color }"></span>{{ s.label }}<b>{{ s.value }}</b>
              </div>
            </div>
          </div>
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">近期平台事件</div></div>
            <div class="feed">
              <div class="feed-item"><div class="f-body"><b>新增租户</b><p>明德书院 · 基础版</p></div><span class="f-time">今天</span></div>
              <div class="feed-item"><div class="f-body"><b>方案升级</b><p>展望未来学院 · 旗舰版</p></div><span class="f-time">昨天</span></div>
              <div class="feed-item"><div class="f-body"><b>配额告警</b><p>某租户参与者接近上限</p></div><span class="f-time">2 天前</span></div>
            </div>
          </div>
        </div>
      </div>
    </main>
  </AppShell>
</template>

<style scoped>
.stat-card {
  background: #fff;
}
.tname {
  display: flex;
  align-items: center;
  gap: 12px;
}
.tlogo {
  width: 36px;
  height: 36px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  background: linear-gradient(135deg, #c9a463, #a98a4f);
  color: #fff;
  font-family: var(--serif);
  font-size: 18px;
  flex: 0 0 36px;
}
.tname .nm {
  font-weight: 600;
}
.tname .sub {
  font-size: 11.5px;
  color: var(--muted);
  margin-top: 2px;
}
</style>
