<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import QrImage from '../components/QrImage.vue';
import Modal from '../components/Modal.vue';
import { participantApi } from '../api/client';
import type { Participant } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';

const previewMode = ref<'paper' | 'digital'>('paper');
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));
const eventName = computed(() => ev.value?.name || '二维码打印');

const items = ref<Participant[]>([]);
const pageSize = 21;
const page = ref(1);
const total = ref(0);
const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize)));
let requestId = 0;
let searchTimer: ReturnType<typeof setTimeout> | undefined;
const loading = ref(false);
const search = ref('');
const area = ref('ALL');
const selected = ref<Record<string, boolean>>({});

const areas = ['ALL', 'A', 'B', 'C'];

const selectedCount = computed(() => Object.values(selected.value).filter(Boolean).length);
const allSelected = computed(() => items.value.length > 0 && items.value.every((p) => selected.value[p.id]));
const someSelected = computed(() => !allSelected.value && items.value.some((p) => selected.value[p.id]));

function toggleAll() {
  const v = !allSelected.value;
  const next = { ...selected.value };
  items.value.forEach((p) => (next[p.id] = v));
  selected.value = next;
}

async function load() {
  const request = ++requestId;
  syncEventList(authState.events);
  loading.value = true;
  items.value = [];
  try {
    const res = await participantApi.list(eventId.value, {
      page: page.value,
      pageSize,
      search: search.value.trim() || undefined,
      area: area.value,
    });
    if (request !== requestId) return;
    total.value = res.total;
    // A participant may have been removed since the previous page was loaded.
    if (page.value > totalPages.value) {
      page.value = totalPages.value;
      await load();
      return;
    }
    items.value = res.items;
  } catch (e) {
    if (request !== requestId) return;
    total.value = 0;
    page.value = 1;
    toastError(e);
  } finally {
    if (request === requestId) loading.value = false;
  }
}

function goPage(next: number) {
  if (loading.value || next < 1 || next > totalPages.value || next === page.value) return;
  page.value = next;
  void load();
}

watch([eventId, search, area], ([nextEvent, nextSearch], [previousEvent, previousSearch]) => {
  clearTimeout(searchTimer);
  requestId++;
  page.value = 1;
  if (nextEvent !== previousEvent) selected.value = {};
  if (!nextEvent) return;
  loading.value = true;
  searchTimer = setTimeout(() => { void load(); }, nextSearch !== previousSearch ? 250 : 0);
});

onBeforeUnmount(() => {
  requestId++;
  clearTimeout(searchTimer);
});

/* reissue confirm */
const confirmOpen = ref(false);
const target = ref<Participant | null>(null);
const busy = ref(false);
const versionBump = ref<Record<string, number>>({});

function askReissue(p: Participant) {
  target.value = p;
  confirmOpen.value = true;
}

async function doReissue() {
  if (!target.value) return;
  busy.value = true;
  try {
    const res = await participantApi.reissueQr(eventId.value, target.value.id);
    versionBump.value[target.value.id] = res.tokenVersion;
    toast.success(`已为 ${target.value.name} 补发新码（v${res.tokenVersion}）`);
    confirmOpen.value = false;
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

function doPrint() {
  window.print();
}

function exportPdf() {
  toast.info('导出 PDF：请在打印对话框中选择「另存为 PDF」');
  window.print();
}

onMounted(load);
</script>

<template>
  <AppShell crumb="运营管理 / 二维码与补发" active-key="qr-print">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">QR Badges · 签到凭证</div>
          <h2>二维码与补发</h2>
          <p>{{ eventName }} · 每位参与者一张唯一凭证 · 重印只读，补发换码 · 已选 {{ selectedCount }} 张</p>
        </div>
        <div class="head-actions">
          <router-link class="btn ghost" :to="`/events/${eventId}/participants`"><Icon name="right" style="transform: rotate(180deg)" />返回名录</router-link>
          <button class="btn ghost" :disabled="loading || !items.length" @click="exportPdf"><Icon name="download" />导出 PDF</button>
          <button class="btn primary" :disabled="loading || !items.length" @click="doPrint"><Icon name="printer" />打印本页</button>
        </div>
      </div>

      <div class="print-bar">
        <div class="credential-preview" role="group" aria-label="凭证预览样式"><button :aria-pressed="previewMode === 'paper'" @click="previewMode = 'paper'">纸质凭证</button><button :aria-pressed="previewMode === 'digital'" @click="previewMode = 'digital'">电子剧场凭证</button></div>
        <div class="searchbox" style="width: 240px; box-shadow: none">
          <Icon name="search" />
          <input v-model="search" placeholder="搜索姓名或编号…" />
        </div>
        <div class="chip-row">
          <button v-for="a in areas" :key="a" class="chip" :class="{ active: area === a }" @click="area = a">{{ a === 'ALL' ? '全部' : a + ' 区' }}</button>
        </div>
        <div class="grow"></div>
        <label class="btn sm ghost" style="cursor: pointer"><input type="checkbox" :checked="allSelected" :indeterminate="someSelected" :disabled="loading || !items.length" style="margin-right: 6px" @change="toggleAll" />全选本页</label>
        <span class="pill gold">{{ total }} 张</span>
        <span class="pill green"><span class="dot"></span>已生成</span>
        <span class="pill blue"><Icon name="printer" />A4 · 9 张 / 页</span>
      </div>

      <div class="sheet" :class="{ 'digital-sheet': previewMode === 'digital' }">
        <div v-if="loading" class="tc muted" style="padding: 40px">加载中…</div>
        <div v-else class="sheet-grid">
          <div v-for="p in items" :key="p.id" class="qr-card" :class="{ picked: selected[p.id] }">
            <label class="qr-check"><input v-model="selected[p.id]" type="checkbox" /></label>
            <div class="qr-code">
              <QrImage :key="`${p.id}-${versionBump[p.id] || 0}`" :event-id="eventId" :participant-id="p.id" :size="74" />
            </div>
            <div class="qr-meta">
              <b>{{ p.name }}</b>
              <div class="qc">{{ p.code }}</div>
              <div class="qs">{{ p.seatNo }} · {{ p.college }}</div>
              <button class="btn sm ghost" style="margin-top: 4px; padding: 2px 6px; font-size: 10.5px" @click="askReissue(p)"><Icon name="refresh" />补发</button>
            </div>
          </div>
          <div v-if="!items.length" class="tc muted" style="grid-column: 1 / -1; padding: 40px">暂无参与者二维码</div>
        </div>
      </div>

      <nav class="qr-pagination between mt16" aria-label="二维码分页">
        <span class="fs12 muted" role="status" aria-live="polite">显示 {{ items.length ? (page - 1) * pageSize + 1 : 0 }}–{{ items.length ? (page - 1) * pageSize + items.length : 0 }} / 共 {{ total }} 张 · 每页 {{ pageSize }} 张</span>
        <div class="row" style="gap: 6px">
          <button class="btn sm ghost" aria-label="上一页" :disabled="loading || page <= 1" @click="goPage(page - 1)"><Icon name="right" style="transform: rotate(180deg)" /></button>
          <span class="fs12" aria-current="page">第 {{ page }} / {{ totalPages }} 页</span>
          <button class="btn sm ghost" aria-label="下一页" :disabled="loading || page >= totalPages" @click="goPage(page + 1)"><Icon name="right" /></button>
        </div>
      </nav>

      <Modal v-model="confirmOpen" title="补发新二维码" subtitle="原码将立即失效">
        <p class="fs14">确定为 <b>{{ target?.name }}</b>（{{ target?.code }}）补发新的二维码吗？补发后原二维码立即失效。</p>
        <template #footer>
          <button class="btn ghost" @click="confirmOpen = false">取消</button>
          <button class="btn gold" :disabled="busy" @click="doReissue">{{ busy ? '处理中…' : '确认补发' }}</button>
        </template>
      </Modal>
    </main>
  </AppShell>
</template>

<style scoped>
.print-bar {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 20px;
}
.qr-check {
  position: absolute;
  top: 8px;
  right: 8px;
}
.qr-card {
  position: relative;
}
.qr-card.picked {
  outline: 2px solid var(--gold);
  outline-offset: 1px;
}
@media (max-width: 760px) {
  .qr-pagination {
    flex-wrap: wrap;
    gap: 12px;
  }
  .print-bar {
    gap: 8px;
  }
  .print-bar .searchbox {
    width: 100% !important;
  }
}
@media print {
  .qr-pagination {
    display: none !important;
  }
}
</style>
