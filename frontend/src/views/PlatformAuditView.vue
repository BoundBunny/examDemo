<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import { tenantApi } from '../api/client';
import type { PlatformAuditEntry } from '../api/types';
import { toastError } from '../composables/toast';
import { fmtDateTime } from '../utils/format';

const loading = ref(true);
const rows = ref<PlatformAuditEntry[]>([]);
const search = ref('');

const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  if (!q) return rows.value;
  return rows.value.filter((r) =>
    [r.actorName, r.action, r.targetType, r.tenantName, r.roleCode, r.outcome]
      .filter(Boolean)
      .some((v) => String(v).toLowerCase().includes(q)),
  );
});

function outcomeTone(o?: string): string {
  if (!o) return 'gray';
  return o === 'SUCCESS' || o === 'OK' ? 'green' : 'red';
}

async function load() {
  loading.value = true;
  try { rows.value = await tenantApi.audit(200); }
  catch (e) { rows.value = []; toastError(e); }
  finally { loading.value = false; }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="平台 / 平台审计" active-key="platform-audit">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Platform · Audit</div>
          <h2>平台审计</h2>
          <p>跨租户的平台级操作留痕：租户创建、管理员变更、租户注销等关键动作，可追溯到操作人。</p>
        </div>
        <div class="head-actions">
          <div class="searchbox" style="width: 230px"><Icon name="search" /><input v-model="search" placeholder="搜索操作人 / 动作…" /></div>
          <button class="btn ghost" @click="load"><Icon name="refresh" />刷新</button>
        </div>
      </div>

      <div class="card pad">
        <div class="sec-head" style="margin-bottom: 12px">
          <div><div class="sec-title">审计事件</div><div class="sec-sub">共 {{ filtered.length }} 条</div></div>
        </div>
        <div class="table-wrap">
          <table class="tbl">
            <thead>
              <tr><th>时间</th><th>操作人</th><th>角色</th><th>动作</th><th>对象</th><th>租户</th><th>结果</th></tr>
            </thead>
            <tbody>
              <tr v-for="r in filtered" :key="r.id">
                <td class="fs13 muted" style="white-space: nowrap">{{ fmtDateTime(r.createdAt) }}</td>
                <td class="fs13">{{ r.actorName || '—' }}</td>
                <td class="fs13 muted">{{ r.roleCode || '—' }}</td>
                <td class="fs13"><code style="font-size: 12px">{{ r.action }}</code></td>
                <td class="fs13 muted">{{ r.targetType || '—' }}</td>
                <td class="fs13 muted">{{ r.tenantName || r.tenantId || '—' }}</td>
                <td><span class="pill" :class="outcomeTone(r.outcome)">{{ r.outcome || '—' }}</span></td>
              </tr>
              <tr v-if="!loading && !filtered.length">
                <td colspan="7" class="muted" style="text-align: center; padding: 28px">暂无审计记录</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </main>
  </AppShell>
</template>
