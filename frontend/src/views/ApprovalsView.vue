<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import Icon from '../components/Icon.vue';
import { rescanApi } from '../api/client';
import type { RescanRequest } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { avatarClass, fmtDateTime, initials } from '../utils/format';

const route = useRoute();
const eventId = useEventId();

const items = ref<RescanRequest[]>([]);
const loading = ref(true);
const showRules = ref(false);
const filter = ref<'PENDING' | 'APPROVED' | 'REJECTED' | ''>('PENDING');
const busyId = ref<string | null>(null);

const chips = [
  { k: 'PENDING', label: '待审批' },
  { k: 'APPROVED', label: '已通过' },
  { k: 'REJECTED', label: '已驳回' },
  { k: '', label: '全部' },
] as const;

const pending = computed(() => items.value.filter((r) => r.status === 'PENDING'));
const approvedToday = computed(() => items.value.filter((r) => r.status === 'APPROVED').length);
const expired = computed(() => items.value.filter((r) => r.status === 'EXPIRED').length);

function scopeText(scope: string) {
  return scope === 'STAGE' ? '舞台入队' : scope === 'CHECKIN' ? '签到' : scope;
}

async function load() {
  loading.value = true;
  try {
    items.value = await rescanApi.list(eventId.value, filter.value || undefined);
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

async function act(id: string, kind: 'approve' | 'reject' | 'revoke') {
  busyId.value = id;
  try {
    await rescanApi[kind](eventId.value, id);
    toast.success(kind === 'approve' ? '已批准放行' : kind === 'reject' ? '已驳回申请' : '已撤销授权');
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    busyId.value = null;
  }
}

async function copyRequestId(id: string) {
  try {
    await navigator.clipboard.writeText(id);
    toast.success('许可编号已复制，可在签到台/入队页粘贴使用');
  } catch {
    toast.warn(`请手动复制许可编号：${id}`);
  }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="运营管理 / 重扫审批" active-key="approvals">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Rescan · 重扫审批</div>
          <h2>重扫与补签审批</h2>
          <p>审批参与者的重复扫码 / 重复入队申请，控制现场秩序与数据一致性。</p>
        </div>
        <div class="head-actions">
          <button class="rules-trigger" type="button" aria-label="查看审批规则" title="审批规则" aria-haspopup="dialog" :aria-expanded="showRules" @click="showRules = true">
            <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 6v8" /><circle cx="12" cy="18" r="1" /></svg>
          </button>
          <button class="btn ghost"><Icon name="filter" />筛选</button>
        </div>
      </div>

      <div class="kpi-grid">
        <div class="kpi accent">
          <div class="k-top"><span class="k-ico"><Icon name="shield" /></span><span class="pill amber">待审批</span></div>
          <div class="k-val">{{ pending.length }}</div>
          <div class="k-foot"><span>待处理申请</span></div>
        </div>
        <div class="kpi">
          <div class="k-top"><span class="k-ico"><Icon name="checkCircle" /></span></div>
          <div class="k-val">{{ approvedToday }}</div>
          <div class="k-foot"><span>已通过</span></div>
        </div>
        <div class="kpi">
          <div class="k-top"><span class="k-ico"><Icon name="clock" /></span></div>
          <div class="k-val">{{ expired }}</div>
          <div class="k-foot"><span>已过期</span></div>
        </div>
        <div class="kpi">
          <div class="k-top"><span class="k-ico"><Icon name="history" /></span></div>
          <div class="k-val small">1.5 分</div>
          <div class="k-foot"><span>平均处理时长</span></div>
        </div>
      </div>

      <div class="grid">
        <div class="card pad">
          <div class="sec-head" style="margin-bottom: 4px">
            <div><div class="sec-title">申请列表</div><div class="sec-sub">按创建时间排序</div></div>
          </div>
          <div class="chip-row" style="margin: 12px 0 6px">
            <button v-for="c in chips" :key="c.k" class="chip" :class="{ active: filter === c.k }" @click="filter = c.k; load()">{{ c.label }}</button>
          </div>

          <div v-if="loading" class="fs13 muted" style="padding: 30px 0; text-align: center">加载中…</div>
          <div v-else-if="!items.length" class="fs13 muted" style="padding: 30px 0; text-align: center">暂无申请记录</div>

          <div v-for="r in items" :key="r.id" class="req-card">
            <div class="row between" style="align-items: flex-start">
              <div class="row" style="gap: 12px">
                <span class="avatar" :class="avatarClass(r.participantName)">{{ initials(r.participantName) }}</span>
                <div>
                  <div class="row" style="gap: 8px"><b class="fs14">{{ r.participantName }}</b><StatusPill :status="r.status" /></div>
                  <div class="fs12 muted mt4">{{ scopeText(r.scope) }} · 基准轮次 签到 {{ r.baseCheckinRound }} / 舞台 {{ r.baseStageRound }}</div>
                </div>
              </div>
              <span class="fs12 muted">{{ fmtDateTime(r.createdAt) }}</span>
            </div>
            <div class="entry-card" style="margin-top: 12px; background: var(--page-bg)">
              <div class="fs12 muted">申请原因</div>
              <div class="fs13 mt4">{{ r.reason || '—' }}</div>
            </div>
            <div class="row between" style="margin-top: 12px">
              <div class="fs12 muted">有效期至 {{ fmtDateTime(r.expiresAt) }}</div>
              <div class="row" style="gap: 8px">
                <template v-if="r.status === 'PENDING'">
                  <button class="btn ghost sm" :disabled="busyId === r.id" @click="act(r.id, 'reject')">驳回</button>
                  <button class="btn gold sm" :disabled="busyId === r.id" @click="act(r.id, 'approve')">批准放行</button>
                </template>
                <template v-else-if="r.status === 'APPROVED'">
                  <button class="btn soft sm" :disabled="busyId === r.id" @click="copyRequestId(r.id)"><Icon name="copy" />复制许可编号</button>
                  <button class="btn ghost sm" :disabled="busyId === r.id" @click="act(r.id, 'revoke')">撤销授权</button>
                </template>
                <span v-else class="fs12 muted">已于 {{ fmtDateTime(r.approvedAt) }} 处理</span>
              </div>
            </div>
          </div>
        </div>
      </div>
    </main>
    <Modal v-model="showRules" title="审批规则" :width="520">
      <div class="kv"><span class="k">审批权限</span><span class="v">运营管理员</span></div>
      <div class="kv"><span class="k">有效期</span><span class="v">批准后 30 分钟内有效</span></div>
      <div class="kv"><span class="k">适用范围</span><span class="v">单次重扫 / 单次入队</span></div>
      <div class="kv"><span class="k">冷却时间</span><span class="v">同一人 10 分钟内仅限一次</span></div>
    </Modal>
  </AppShell>
</template>

<style scoped>
.rules-trigger {
  display: grid;
  place-items: center;
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  padding: 0;
  border: 1px solid var(--line);
  border-radius: 50%;
  color: var(--ink);
  background: var(--paper);
  cursor: pointer;
  transition: color .2s ease, border-color .2s ease, background .2s ease;
}
.rules-trigger svg {
  width: 20px;
  height: 20px;
  fill: currentColor;
  stroke: currentColor;
  stroke-width: 1.8;
  stroke-linecap: round;
}
.rules-trigger:hover {
  color: var(--accent);
  border-color: var(--accent);
  background: var(--accent-soft);
}
.rules-trigger:focus-visible {
  outline: 2px solid var(--accent);
  outline-offset: 3px;
}

.req-card {
  position: relative;
  border: 1px solid var(--line);
  border-radius: var(--r-lg);
  padding: 16px 18px;
  margin-top: 14px;
  background: #fff;
}
.req-card::before {
  content: '';
  position: absolute;
  left: 0;
  top: 16px;
  bottom: 16px;
  width: 3px;
  border-radius: 3px;
  background: var(--gold);
}
</style>
