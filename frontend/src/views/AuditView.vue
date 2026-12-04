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
    <main class="page audit-page">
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

      <section class="audit-workspace" aria-label="审计日志工作区">
        <div class="card pad audit-filters">
          <div class="row between wrap" style="gap: 12px">
            <div class="chip-row">
              <button v-for="c in chips" :key="c.k" class="chip" :class="{ active: filter === c.k }" @click="filter = c.k">{{ c.label }}</button>
            </div>
            <div class="searchbox" style="width: 260px"><Icon name="search" /><input v-model="search" placeholder="搜索操作人、参与者或动作…" /></div>
          </div>
        </div>

        <div class="audit-layout">
          <section class="card pad audit-records" aria-labelledby="audit-records-title">
            <div class="sec-head" style="margin-bottom: 6px">
              <div><div id="audit-records-title" class="sec-title">操作记录</div><div class="sec-sub">共 {{ filtered.length }} 条</div></div>
            </div>
            <div class="audit-scroll audit-records-scroll" tabindex="0" role="region" aria-label="操作记录列表">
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
          </section>

          <aside class="audit-sidebar" aria-label="审计统计">
            <section class="card pad audit-overview">
              <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">今日概览</div></div>
              <div class="audit-totals">
                <div class="card pad" style="background: var(--page-bg)"><div class="fs12 muted">总记录</div><div class="serif-num" style="font-size: 28px">{{ items.length }}</div></div>
                <div class="card pad" style="background: var(--page-bg)"><div class="fs12 muted">筛选结果</div><div class="serif-num" style="font-size: 28px">{{ filtered.length }}</div></div>
              </div>
            </section>
            <section class="card pad audit-actors">
              <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">活跃操作人</div></div>
              <div class="feed audit-scroll" tabindex="0" role="region" aria-label="活跃操作人列表">
                <div v-for="[name, cnt] in activeActors" :key="name" class="feed-item">
                  <div class="f-body"><b>{{ name }}</b><p>{{ cnt }} 次操作</p></div>
                  <span class="f-time">{{ cnt }}</span>
                </div>
                <div v-if="!activeActors.length" class="fs12 muted">暂无数据</div>
              </div>
            </section>
          </aside>
        </div>
      </section>
    </main>
  </AppShell>
</template>

<style scoped>
.page.audit-page { padding-top: 82px; padding-bottom: 0; }
.audit-workspace {
  display: flex;
  flex-direction: column;
  height: 100dvh;
  min-height: 0;
  padding-bottom: 20px;
}
.audit-page > .pg-head {
  min-height: 0;
  margin-bottom: 16px;
  padding: 0 0 16px;
  gap: 12px;
}
.audit-page > .pg-head::before { top: -82px; }
.audit-page > .pg-head,
.audit-filters { flex-shrink: 0; }
.audit-filters { margin-bottom: 18px; }
.audit-layout {
  display: grid;
  gap: 18px;
  grid-template-columns: minmax(0, 1.7fr) minmax(0, 1fr);
  align-items: stretch;
  flex: 1;
  min-height: 0;
}
.audit-records,
.audit-actors {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
}
.audit-records > .sec-head,
.audit-actors > .sec-head { flex-shrink: 0; }
.audit-totals { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.audit-sidebar {
  display: grid;
  grid-template-rows: auto minmax(0, 1fr);
  gap: 18px;
  min-width: 0;
  min-height: 0;
}
.audit-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  /* The shared overlay scrollbar never consumes card content width. */
}
.audit-scroll:focus-visible { outline-offset: 2px; }
@media (max-width: 900px) {
  .audit-layout { grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr); }
  .audit-filters { padding: 14px; }
  .audit-filters .searchbox { flex: 1; min-width: 190px; }
}
@media (max-width: 600px) {
  .page.audit-page { padding-top: 78px; }
  .audit-workspace { padding-bottom: 12px; }
  .audit-page > .pg-head {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto;
    align-items: center;
    gap: 4px 12px;
    margin-bottom: 12px;
    padding-bottom: 12px;
  }
  .audit-page > .pg-head::before { top: -78px; }
  .audit-page > .pg-head > div:first-child { display: contents; }
  .audit-page > .pg-head .eyebrow { grid-column: 1 / -1; }
  .audit-page > .pg-head h2 { font-size: 20px; margin-top: 0; }
  .audit-page > .pg-head p { grid-column: 1 / -1; font-size: 11px; margin-top: 0; }
  .audit-page > .pg-head .head-actions { grid-column: 2; grid-row: 2; margin-top: 0; width: auto; }
  .audit-page > .pg-head .btn { padding: 8px; font-size: 11px; gap: 4px; }
  .audit-filters { margin-bottom: 12px; }
  .audit-page .audit-filters { padding: 10px 12px; }
  .audit-filters > .row { gap: 8px !important; }
  .audit-filters .chip-row { gap: 5px; }
  .audit-filters .chip { padding: 5px 10px; }
  .audit-filters .searchbox { min-width: 100%; }
  .audit-layout { grid-template-columns: minmax(0, 1fr); grid-template-rows: minmax(0, 1fr) auto; gap: 12px; }
  .audit-sidebar {
    grid-template-columns: repeat(2, minmax(0, 1fr));
    grid-template-rows: minmax(0, 1fr);
    gap: 12px;
    height: clamp(112px, 20dvh, 168px);
  }
  .audit-page .audit-records,
  .audit-page .audit-overview,
  .audit-page .audit-actors { padding: 12px; }
  .audit-totals { gap: 6px; }
  .audit-totals .fs12 { white-space: nowrap; }
  .audit-page .audit-overview .card { padding: 8px; }
  .audit-page .audit-overview .serif-num { font-size: 24px !important; }
  .audit-page .audit-sidebar .sec-title { font-size: 15px; }
  .audit-page .audit-sidebar .sec-head { margin-bottom: 8px !important; }
  .audit-page .audit-sidebar .fs12 { font-size: 10px; }
  .audit-page .audit-records .sec-title { font-size: 17px; }
  .audit-page .audit-records .sec-sub { font-size: 11px; }
  .aud-row { gap: 8px; }
  .aud-row > .grow { min-width: 0; overflow-wrap: anywhere; }
  .aud-row > .row { flex-direction: column; align-items: flex-end !important; gap: 4px !important; flex-shrink: 0; }
}

@media (max-width: 600px) and (max-height: 700px) {
  .audit-page > .pg-head { margin-bottom: 8px; padding-bottom: 8px; }
  .audit-filters { margin-bottom: 8px; }
  .audit-page .audit-filters { padding-block: 8px; }
  .audit-layout { gap: 8px; }
  .audit-sidebar { height: 108px; }
  .audit-page .audit-overview { padding: 10px; }
  .audit-page .audit-overview .sec-head { margin-bottom: 4px !important; }
  .audit-page .audit-overview .card { padding: 6px; }
  .audit-page .audit-overview .serif-num { font-size: 20px !important; }
  .audit-page .aud-day { padding: 8px 0 6px; }
}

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
  background: var(--accent-soft);
  color: var(--gold-ink);
}
.aud-ico.gray {
  background: var(--paper);
  color: var(--muted);
}
</style>
