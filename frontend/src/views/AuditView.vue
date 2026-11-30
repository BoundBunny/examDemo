<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import { auditApi } from '../api/client';
import type { AuditEntry } from '../api/types';
import { toastError } from '../composables/toast';
import { fmtDate, fmtTime } from '../utils/format';

const route = useRoute();
const eventId = useEventId();

const items = ref<AuditEntry[]>([]);
const loading = ref(true);
const search = ref('');
const filter = ref<'ALL' | 'CHECKIN' | 'STAGE' | 'APPROVAL' | 'SYS'>('ALL');

const chips = [
  { k: 'ALL', label: '全部' },
  { k: 'CHECKIN', label: '签到' },
  { k: 'STAGE', label: '舞台' },
  { k: 'APPROVAL', label: '审批' },
  { k: 'SYS', label: '系统' },
] as const;

function category(a: AuditEntry): 'CHECKIN' | 'STAGE' | 'APPROVAL' | 'SYS' {
  const act = (a.action || '').toUpperCase();
  if (act.includes('SCAN') || act.includes('CHECKIN') || act.includes('CHECK_IN')) return 'CHECKIN';
  if (act.includes('STAGE') || act.includes('QUEUE') || act.includes('CALL')) return 'STAGE';
  if (act.includes('RESCAN') || act.includes('APPROV') || act.includes('REJECT') || act.includes('REVOKE')) return 'APPROVAL';
  return 'SYS';
}

const iconFor: Record<string, string> = { CHECKIN: 'scan', STAGE: 'mic', APPROVAL: 'shield', SYS: 'settings' };
const toneFor: Record<string, string> = { CHECKIN: 'green', STAGE: 'blue', APPROVAL: 'amber', SYS: 'gray' };

const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  return items.value.filter((a) => {
    if (filter.value !== 'ALL' && category(a) !== filter.value) return false;
    if (!q) return true;
    return (
      (a.actorName || '').toLowerCase().includes(q) ||
      (a.participantName || '').toLowerCase().includes(q) ||
      (a.action || '').toLowerCase().includes(q)
    );
  });
});

const grouped = computed(() => {
  const map = new Map<string, AuditEntry[]>();
  for (const a of filtered.value) {
    const d = fmtDate(a.createdAt);
    if (!map.has(d)) map.set(d, []);
    map.get(d)!.push(a);
  }
  return Array.from(map.entries());
});

const activeActors = computed(() => {
  const c = new Map<string, number>();
  for (const a of items.value) c.set(a.actorName || '未知', (c.get(a.actorName || '未知') || 0) + 1);
  return Array.from(c.entries()).sort((a, b) => b[1] - a[1]).slice(0, 5);
});

async function load() {
  loading.value = true;
  try {
    items.value = await auditApi.list(eventId.value, 100);
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="运营管理 / 审计日志" active-key="audit">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Audit · 审计日志</div>
          <h2>操作审计日志</h2>
          <p>记录现场签到、舞台叫号与审批的全部关键操作，便于追溯。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost"><Icon name="download" />导出日志</button>
        </div>
      </div>

      <div class="card pad" style="margin-bottom: 18px">
        <div class="row between wrap" style="gap: 12px">
          <div class="chip-row">
            <button v-for="c in chips" :key="c.k" class="chip" :class="{ active: filter === c.k }" @click="filter = c.k">{{ c.label }}</button>
          </div>
          <div class="searchbox" style="width: 260px"><Icon name="search" /><input v-model="search" placeholder="搜索操作人、参与者或动作…" /></div>
        </div>
      </div>

      <div class="grid" style="grid-template-columns: 1.7fr 1fr; align-items: start">
        <div class="card pad">
          <div class="sec-head" style="margin-bottom: 6px">
            <div><div class="sec-title">操作记录</div><div class="sec-sub">共 {{ filtered.length }} 条</div></div>
          </div>
          <div v-if="loading" class="fs13 muted" style="padding: 30px 0; text-align: center">加载中…</div>
          <div v-else-if="!filtered.length" class="fs13 muted" style="padding: 30px 0; text-align: center">暂无符合条件的记录</div>

          <template v-for="[day, rows] in grouped" :key="day">
            <div class="aud-day">{{ day }}</div>
            <div v-for="a in rows" :key="a.id" class="aud-row">
              <div class="aud-ico" :class="toneFor[category(a)]"><Icon :name="iconFor[category(a)]" /></div>
              <div class="grow">
                <div class="fs13">
                  <b>{{ a.actorName }}</b>
                  <span class="muted">（{{ a.roleCode }}）</span>
                  <span v-if="a.participantName"> · {{ a.participantName }}</span>
                </div>
                <div class="fs12 muted mt4">
                  {{ a.action }}
                  <span v-if="a.targetType"> · {{ a.targetType }}</span>
                  <span v-if="a.resultCode"> · <span class="mono">{{ a.resultCode }}</span></span>
                </div>
              </div>
              <div class="row" style="gap: 10px; align-items: center">
                <StatusPill v-if="a.outcome" :status="a.outcome === 'SUCCESS' ? 'APPROVED' : a.outcome === 'FAIL' ? 'REJECTED' : a.outcome" :label="a.outcome === 'SUCCESS' ? '成功' : a.outcome === 'FAIL' ? '失败' : a.outcome" />
                <span class="fs12 muted mono">{{ fmtTime(a.createdAt) }}</span>
              </div>
            </div>
          </template>
        </div>

        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">今日概览</div></div>
            <div class="grid g2" style="gap: 12px">
              <div class="card pad" style="background: #faf7f0"><div class="fs12 muted">总记录</div><div class="serif-num" style="font-size: 28px">{{ items.length }}</div></div>
              <div class="card pad" style="background: #faf7f0"><div class="fs12 muted">筛选结果</div><div class="serif-num" style="font-size: 28px">{{ filtered.length }}</div></div>
            </div>
          </div>
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">活跃操作人</div></div>
            <div class="feed">
              <div v-for="[name, cnt] in activeActors" :key="name" class="feed-item">
                <div class="f-body"><b>{{ name }}</b><p>{{ cnt }} 次操作</p></div>
                <span class="f-time">{{ cnt }}</span>
              </div>
              <div v-if="!activeActors.length" class="fs12 muted">暂无数据</div>
            </div>
          </div>
          <div class="card pad" style="background: #fbf7ef">
            <div class="fs13 fw6 mb8"><Icon name="info" /> 说明</div>
            <div class="fs12 muted" style="line-height: 1.8">审计日志按时间倒序展示，最多显示最近 100 条记录，数据不可修改。</div>
          </div>
        </div>
      </div>
    </main>
  </AppShell>
</template>

<style scoped>
.aud-day {
  font-size: 12px;
  color: var(--muted);
  letter-spacing: 1px;
  padding: 18px 0 10px;
  border-bottom: 1px solid var(--line-2);
  margin-bottom: 6px;
}
.aud-row {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 12px 0;
  border-bottom: 1px dashed var(--line-2);
}
.aud-ico {
  width: 32px;
  height: 32px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  flex: 0 0 32px;
}
.aud-ico.green {
  background: #eef4ee;
  color: #3c6a4b;
}
.aud-ico.blue {
  background: #e9eef5;
  color: #33527a;
}
.aud-ico.amber {
  background: #f7edda;
  color: #8a6420;
}
.aud-ico.gray {
  background: #f0eee8;
  color: #6d6659;
}
</style>
