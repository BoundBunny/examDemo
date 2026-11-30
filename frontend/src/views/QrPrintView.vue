<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import Icon from '../components/Icon.vue';
import QrImage from '../components/QrImage.vue';
import Modal from '../components/Modal.vue';
import { participantApi } from '../api/client';
import type { Participant } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';

const route = useRoute();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));
const eventName = computed(() => ev.value?.name || '二维码打印');

const items = ref<Participant[]>([]);
const loading = ref(false);
const search = ref('');
const area = ref('ALL');
const selected = ref<Record<string, boolean>>({});

const areas = ['ALL', 'A', 'B', 'C'];

const filtered = computed(() =>
  items.value.filter((p) => {
    const matchArea = area.value === 'ALL' || (p.seatNo || '').toUpperCase().startsWith(area.value);
    const matchSearch = !search.value || p.name.includes(search.value) || p.code.includes(search.value);
    return matchArea && matchSearch;
  }),
);

const selectedCount = computed(() => Object.values(selected.value).filter(Boolean).length);
const allSelected = computed(() => filtered.value.length > 0 && filtered.value.every((p) => selected.value[p.id]));

function toggleAll() {
  const v = !allSelected.value;
  const next = { ...selected.value };
  filtered.value.forEach((p) => (next[p.id] = v));
  selected.value = next;
}

async function load() {
  syncEventList(authState.events);
  loading.value = true;
  try {
    const res = await participantApi.list(eventId.value, { page: 1, pageSize: 60 });
    items.value = res.items;
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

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
  <div class="print-page">
    <div class="print-toolbar">
      <router-link class="btn sm ghost" :to="`/events/${eventId}/participants`"><Icon name="right" style="transform: rotate(180deg)" />返回</router-link>
      <div class="row" style="gap: 10px">
        <span class="fs13 fw6">{{ eventName }} · 二维码打印</span>
        <span class="pill gold">{{ filtered.length }} 张</span>
      </div>
      <div class="grow"></div>
      <div class="searchbox" style="width: 220px; box-shadow: none">
        <Icon name="search" />
        <input v-model="search" placeholder="搜索姓名或编号…" />
      </div>
      <div class="chip-row">
        <button v-for="a in areas" :key="a" class="chip" :class="{ active: area === a }" @click="area = a">{{ a === 'ALL' ? '全部' : a + ' 区' }}</button>
      </div>
      <label class="btn sm ghost" style="cursor: pointer"><input type="checkbox" :checked="allSelected" style="margin-right: 6px" @change="toggleAll" />全选</label>
      <button class="btn ghost sm" @click="exportPdf"><Icon name="download" />导出 PDF</button>
      <button class="btn primary sm" @click="doPrint"><Icon name="printer" />打印本页</button>
    </div>

    <div class="sheet">
      <div class="between mb16">
        <div>
          <div class="eyebrow" style="font-size: 11px; letter-spacing: 2px; color: var(--gold); font-weight: 600">QR BADGES · 签到凭证</div>
          <h2 class="serif" style="font-size: 24px; margin-top: 4px">{{ area === 'ALL' ? '全部' : area + ' 区' }} · 第 1 页</h2>
          <div class="fs12 muted mt4">每张凭证仅对应一位参与者 · 重印只读，补发换码 · 已选 {{ selectedCount }} 张</div>
        </div>
        <div class="row" style="gap: 8px">
          <span class="pill green"><span class="dot"></span>已生成</span>
          <span class="pill blue"><Icon name="printer" />A4 · 9 张 / 页</span>
        </div>
      </div>

      <div v-if="loading" class="tc muted" style="padding: 40px">加载中…</div>
      <div v-else class="sheet-grid">
        <div v-for="p in filtered" :key="p.id" class="qr-card" :class="{ picked: selected[p.id] }">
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
        <div v-if="!filtered.length" class="tc muted" style="grid-column: 1 / -1; padding: 40px">暂无参与者二维码</div>
      </div>

      <div class="card pad mt24" style="display: flex; gap: 16px; align-items: flex-start; background: #fbf3e1; border-color: var(--gold-soft)">
        <span class="k-ico" style="width: 40px; height: 40px; border-radius: 11px; background: #fff; color: var(--gold-ink); display: grid; place-items: center; flex: 0 0 40px"><Icon name="refresh" /></span>
        <div class="grow">
          <div class="fw6" style="font-size: 14px">补发说明</div>
          <div class="fs12 muted mt4" style="line-height: 1.7">若参与者遗失原码，请使用「补发」生成新码 —— 新码生效后原码自动失效，且不改变签到状态；「重印」仅重新打印同一码，不做任何变更。重扫需管理员审批后方可放行。</div>
        </div>
      </div>
    </div>

    <Modal v-model="confirmOpen" title="补发新二维码" subtitle="原码将立即失效">
      <p class="fs14">确定为 <b>{{ target?.name }}</b>（{{ target?.code }}）补发新的二维码吗？补发后原二维码立即失效。</p>
      <template #footer>
        <button class="btn ghost" @click="confirmOpen = false">取消</button>
        <button class="btn gold" :disabled="busy" @click="doReissue">{{ busy ? '处理中…' : '确认补发' }}</button>
      </template>
    </Modal>
  </div>
</template>

<style scoped>
.print-page {
  padding: 22px 26px 40px;
  max-width: 1200px;
  margin: 0 auto;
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
</style>
