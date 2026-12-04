<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import DateTime24Input from '../components/DateTime24Input.vue';
import { eventApi, meApi } from '../api/client';
import type { EventSummary } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { authState } from '../stores/auth';
import { eventState, selectEvent, syncEventList } from '../stores/events';
import { avatarClass, fmtDate, initials, pct } from '../utils/format';

const loading = ref(false);
const search = ref('');
const filter = ref('ALL');
const canCreate = computed(() => authState.user?.sysRole === 'TENANT_ADMIN');
const showCreate = ref(false);
const creating = ref(false);
const createForm = reactive({ code: '', name: '', venue: '', startsAt: '', endsAt: '' });

function openCreate() {
  if (!canCreate.value || creating.value) return;
  Object.assign(createForm, { code: '', name: '', venue: '', startsAt: '', endsAt: '' });
  showCreate.value = true;
}

async function submitCreate() {
  if (!canCreate.value || creating.value) return;
  const code = createForm.code.trim();
  const name = createForm.name.trim();
  if (!/^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/.test(code)) {
    toast.warn('活动编码须为 1–64 位字母、数字、下划线或短横线，且以字母或数字开头');
    return;
  }
  if (!name || name.length > 128 || createForm.venue.trim().length > 255) {
    toast.warn('请填写活动名称（不超过 128 个字符），场地不超过 255 个字符');
    return;
  }
  const start = createForm.startsAt ? new Date(createForm.startsAt) : null;
  const end = createForm.endsAt ? new Date(createForm.endsAt) : null;
  if ((start && !Number.isFinite(start.getTime())) || (end && !Number.isFinite(end.getTime()))) {
    toast.warn('请选择有效的活动时间');
    return;
  }
  if (start && end && end < start) {
    toast.warn('结束时间不能早于开始时间');
    return;
  }
  creating.value = true;
  try {
    const created = await eventApi.create({
      code, name, venue: createForm.venue.trim() || undefined,
      startsAt: start?.toISOString(), endsAt: end?.toISOString(),
    });
    const list = [created, ...authState.events.filter((event) => event.id !== created.id)];
    authState.events = list;
    syncEventList(list);
    selectEvent(created.id);
    filter.value = 'ALL';
    search.value = '';
    showCreate.value = false;
    toast.success('活动已创建');
  } catch (error) {
    toastError(error);
  } finally {
    creating.value = false;
  }
}

function matchesStatus(status: string, selected: string): boolean {
  if (selected === 'PREPARING') return ['DRAFT', 'READY', 'PREPARING'].includes(status);
  if (selected === 'ENDED') return ['CLOSED', 'ARCHIVED', 'ENDED'].includes(status);
  return selected === 'ALL' || status === selected;
}

function statusLabel(status: string): string {
  return ({ DRAFT: '草稿', READY: '待开始', ONGOING: '进行中', CLOSED: '已结束', ARCHIVED: '已归档', PREPARING: '筹备中', ENDED: '已结束' } as Record<string, string>)[status] || status;
}

const events = computed<EventSummary[]>(() => eventState.list);

const filtered = computed(() =>
  events.value.filter((e) => {
    const matchStatus = matchesStatus(e.status, filter.value);
    const matchSearch = !search.value || e.name.includes(search.value) || e.code.includes(search.value);
    return matchStatus && matchSearch;
  }),
);

const counts = computed(() => ({
  ALL: events.value.length,
  ONGOING: events.value.filter((e) => e.status === 'ONGOING').length,
  PREPARING: events.value.filter((e) => matchesStatus(e.status, 'PREPARING')).length,
  ENDED: events.value.filter((e) => matchesStatus(e.status, 'ENDED')).length,
}));

const featured = computed(() => filtered.value.slice(0, 3));

const heroGradients = [
  'linear-gradient(130deg,var(--dark-stage),var(--dark-bar) 70%,var(--dark-bar))',
  'linear-gradient(130deg,var(--navy-3),var(--dark-stage) 70%,var(--dark-bar))',
  'linear-gradient(130deg,var(--ink-2),var(--navy-3) 60%,var(--dark-stage))',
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
          <button class="btn ghost" :disabled="loading || creating" @click="load"><Icon name="refresh" />刷新</button>
          <button v-if="canCreate" class="btn primary" :disabled="loading || creating" @click="openCreate"><Icon name="plus" />新建活动</button>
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
            <div style="position: absolute; inset: 0; background: radial-gradient(320px 200px at 80% -10%, rgba(126, 144, 218, 0.19), transparent 60%)"></div>
            <div style="position: absolute; top: 16px; left: 16px; background: rgba(255, 255, 255, 0.14); border: 1px solid rgba(255, 255, 255, 0.22); border-radius: 12px; padding: 8px 12px; text-align: center">
              <div class="serif" style="font-size: 22px; color: var(--dark-text); line-height: 1">{{ fmtDate(e.startsAt).slice(8, 10) || '—' }}</div>
              <div style="font-size: 10px; color: var(--dark-muted); letter-spacing: 1px">{{ fmtDate(e.startsAt).slice(0, 7) }}</div>
            </div>
            <span class="pill" style="position: absolute; top: 16px; right: 16px; background: rgba(255, 255, 255, 0.2); color: #fff">{{ statusLabel(e.status) }}</span>
            <div style="position: absolute; left: 16px; bottom: 14px; font-family: var(--serif); font-size: 20px; letter-spacing: 2px; color: var(--dark-text)">{{ e.name }}</div>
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

    <Modal :model-value="showCreate" title="新建活动" subtitle="为本院校创建活动，初始状态为草稿" icon="calendar" :width="600" @update:model-value="showCreate = creating ? true : $event">
      <form id="create-event-form" class="event-create-form" @submit.prevent="submitCreate">
        <fieldset :disabled="creating" class="event-create-fields">
          <div class="field"><label for="event-name">活动名称 *</label><input id="event-name" v-model="createForm.name" class="input" required maxlength="128" placeholder="如 2027 届毕业典礼" /></div>
          <div class="field"><label for="event-code">活动编码 *</label><input id="event-code" v-model="createForm.code" class="input" required maxlength="64" pattern="[A-Za-z0-9][A-Za-z0-9_\-]{0,63}" placeholder="如 GRAD-2027" aria-describedby="event-code-hint" /><p id="event-code-hint" class="fs12 muted">本院校内唯一，可用字母、数字、下划线和短横线，以字母或数字开头。</p></div>
          <div class="field"><label for="event-venue">活动场地</label><input id="event-venue" v-model="createForm.venue" class="input" maxlength="255" placeholder="如 学校大礼堂" /></div>
          <div class="grid g2 event-create-times">
            <div class="field"><label for="event-start">开始时间</label><DateTime24Input id="event-start" v-model="createForm.startsAt" label="开始时间" /></div>
            <div class="field"><label for="event-end">结束时间</label><DateTime24Input id="event-end" v-model="createForm.endsAt" label="结束时间" :min="createForm.startsAt || undefined" /></div>
          </div>
        </fieldset>
      </form>
      <template #footer>
        <button class="btn ghost" :disabled="creating" @click="showCreate = false">取消</button>
        <button class="btn primary" type="submit" form="create-event-form" :disabled="creating">{{ creating ? '创建中…' : '创建活动' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.event-create-fields {
  display: grid;
  gap: 16px;
  min-width: 0;
  margin: 0;
  padding: 0;
  border: 0;
}
.event-create-times .field { min-width: 0; }
@media (max-width: 560px) {
  .event-create-times { grid-template-columns: 1fr; }
}
</style>
