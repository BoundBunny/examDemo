<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import QrImage from '../components/QrImage.vue';
import { participantApi, type ParticipantInput } from '../api/client';
import type { Participant } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';
import { avatarClass, fmtDateTime, initials } from '../utils/format';

const route = useRoute();
const eventId = computed(() => route.params.eventId as string);
const ev = computed(() => findEvent(eventId.value));
const eventName = computed(() => ev.value?.name || '参与者名录');

const items = ref<Participant[]>([]);
const total = ref(0);
const page = ref(1);
const pageSize = ref(20);
const search = ref('');
const status = ref('ALL');
const loading = ref(false);

const statusChips = [
  { key: 'ALL', label: '全部' },
  { key: 'CHECKED_IN', label: '已签到' },
  { key: 'NOT_CHECKED_IN', label: '未签到' },
  { key: 'WAITING', label: '候场中' },
  { key: 'DONE', label: '已完成' },
];

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)));

async function load() {
  syncEventList(authState.events);
  loading.value = true;
  try {
    const res = await participantApi.list(eventId.value, {
      search: search.value || undefined,
      status: status.value === 'ALL' ? undefined : status.value,
      page: page.value,
      pageSize: pageSize.value,
    });
    items.value = res.items;
    total.value = res.total;
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

let searchTimer: ReturnType<typeof setTimeout> | null = null;
watch(search, () => {
  if (searchTimer) clearTimeout(searchTimer);
  searchTimer = setTimeout(() => {
    page.value = 1;
    load();
  }, 320);
});

function pickStatus(key: string) {
  status.value = key;
  page.value = 1;
  load();
}

function goPage(p: number) {
  if (p < 1 || p > totalPages.value) return;
  page.value = p;
  load();
}

/* ---------- create / edit ---------- */
const editorOpen = ref(false);
const editing = ref<Participant | null>(null);
const saving = ref(false);
const form = reactive<ParticipantInput>({
  name: '',
  code: '',
  email: '',
  college: '',
  seatNo: '',
  program: '',
  note: '',
});

function openCreate() {
  editing.value = null;
  Object.assign(form, { name: '', code: '', email: '', college: '', seatNo: '', program: '', note: '' });
  editorOpen.value = true;
}

function openEdit(p: Participant) {
  editing.value = p;
  Object.assign(form, {
    name: p.name,
    code: p.code,
    email: p.email,
    college: p.college,
    seatNo: p.seatNo,
    program: p.program,
    note: p.note,
  });
  editorOpen.value = true;
}

async function save() {
  if (!form.name?.trim()) {
    toast.warn('请填写姓名');
    return;
  }
  saving.value = true;
  try {
    if (editing.value) {
      await participantApi.update(eventId.value, editing.value.id, { ...form });
      toast.success('已更新参与者资料');
    } else {
      await participantApi.create(eventId.value, { ...form });
      toast.success('已创建参与者');
    }
    editorOpen.value = false;
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    saving.value = false;
  }
}

/* ---------- delete ---------- */
const confirmOpen = ref(false);
const deleting = ref<Participant | null>(null);
const deletingBusy = ref(false);

function askDelete(p: Participant) {
  deleting.value = p;
  confirmOpen.value = true;
}

async function doDelete() {
  if (!deleting.value) return;
  deletingBusy.value = true;
  try {
    await participantApi.remove(eventId.value, deleting.value.id);
    toast.success('已删除');
    confirmOpen.value = false;
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    deletingBusy.value = false;
  }
}

/* ---------- QR preview ---------- */
const qrOpen = ref(false);
const qrTarget = ref<Participant | null>(null);
function showQr(p: Participant) {
  qrTarget.value = p;
  qrOpen.value = true;
}

onMounted(load);
</script>

<template>
  <AppShell crumb="工作台 / 参与者名录" active-key="participants">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Participants · 参与者名录</div>
          <h2>参与者与名册</h2>
          <p>{{ eventName }} · 共 {{ total }} 人</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost" @click="toast.info('导入名册功能对接中')"><Icon name="upload" />导入名册</button>
          <button class="btn ghost" @click="toast.info('批量出码请前往二维码与补发页')"><Icon name="qr" />批量出码</button>
          <button class="btn primary" @click="openCreate"><Icon name="plus" />手动建档</button>
        </div>
      </div>

      <!-- import pre-validation (演示数据) -->
      <div class="import-card mb20">
        <div>
          <div class="row" style="gap: 10px">
            <span class="pill gold"><Icon name="checkCircle" size="13" />预校验已完成</span>
            <span class="fs12 muted">graduation_2024.xlsx · 12.6 KB</span>
            <span class="demo-tag">演示数据</span>
          </div>
          <div class="fw6 mt12" style="font-size: 15px">名册已解析，可确认后批量建档</div>
          <div class="fs12 muted mt4">系统已校验必填项、编号唯一性与座位冲突，确认后将生成参与者档案与二维码。</div>
          <div class="im-stats mt16">
            <div class="im-stat"><div class="n">24</div><div class="l">解析行数</div></div>
            <div class="im-stat"><div class="n" style="color: var(--green)">22</div><div class="l">通过</div></div>
            <div class="im-stat"><div class="n" style="color: var(--amber)">2</div><div class="l">警告</div></div>
            <div class="im-stat"><div class="n" style="color: var(--red)">0</div><div class="l">错误</div></div>
          </div>
        </div>
        <div class="entry-card" style="background: #fff">
          <div class="between mb8"><b class="fs13">预校验警告 · 2</b><a class="link-more" href="#" @click.prevent>全部明细<Icon name="right" /></a></div>
          <div class="row" style="gap: 9px; align-items: flex-start; padding: 8px 0; border-bottom: 1px dashed var(--line-2)">
            <Icon name="warn" size="15" style="color: var(--amber); flex: 0 0 15px; margin-top: 2px" />
            <div class="fs12 ink2">座位号 <b>A-04-08</b> 重复（G2024-0009 与 G2024-0019），将自动顺延</div>
          </div>
          <div class="row" style="gap: 9px; align-items: flex-start; padding: 8px 0">
            <Icon name="warn" size="15" style="color: var(--amber); flex: 0 0 15px; margin-top: 2px" />
            <div class="fs12 ink2">邮箱 <b>lisi@…</b> 格式存疑，建议核对后导入</div>
          </div>
          <div class="row mt12" style="gap: 8px">
            <button class="btn sm ghost grow">取消</button>
            <button class="btn sm gold grow" @click="toast.info('批量建档功能对接中')">确认建档</button>
          </div>
        </div>
      </div>

      <!-- filters + table -->
      <div class="card pad">
        <div class="between mb16" style="flex-wrap: wrap; gap: 12px">
          <div class="chip-row">
            <button v-for="c in statusChips" :key="c.key" class="chip" :class="{ active: status === c.key }" @click="pickStatus(c.key)">{{ c.label }}</button>
          </div>
          <div class="row" style="gap: 10px">
            <div class="searchbox" style="width: 240px; box-shadow: none">
              <Icon name="search" />
              <input v-model="search" placeholder="搜索姓名 / 编号 / 座位…" />
            </div>
            <button class="btn sm ghost"><Icon name="filter" />筛选</button>
          </div>
        </div>

        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th style="width: 38px">#</th><th>姓名 / 编号</th><th>邮箱</th><th>学院</th><th>座位号</th><th>签到状态</th><th>舞台阶段</th><th style="text-align: right">操作</th></tr></thead>
            <tbody>
              <tr v-for="(p, i) in items" :key="p.id">
                <td class="idx">{{ String((page - 1) * pageSize + i + 1).padStart(2, '0') }}</td>
                <td>
                  <div class="name-cell">
                    <span class="avatar" :class="avatarClass(p.name)">{{ initials(p.name) }}</span>
                    <div><div class="nm">{{ p.name }}</div><div class="sub mono">{{ p.code }}</div></div>
                  </div>
                </td>
                <td class="fs12" style="color: #4a5563">{{ p.email }}</td>
                <td>{{ p.college }}</td>
                <td class="num">{{ p.seatNo }}</td>
                <td><StatusPill :status="p.checkedIn ? 'CHECKED_IN' : 'NOT_CHECKED_IN'" /></td>
                <td><StatusPill :status="p.stageStatus" /></td>
                <td>
                  <div class="row-actions">
                    <button class="btn sm ghost" title="查看二维码" @click="showQr(p)"><Icon name="qr" /></button>
                    <button class="btn sm ghost" @click="openEdit(p)">编辑</button>
                    <router-link class="btn sm ghost" :to="`/events/${eventId}/participants/${p.id}`">详情</router-link>
                    <button class="btn sm ghost danger" title="删除" @click="askDelete(p)"><Icon name="trash" /></button>
                  </div>
                </td>
              </tr>
              <tr v-if="!items.length && !loading"><td colspan="8" class="tc muted" style="padding: 32px">暂无参与者</td></tr>
              <tr v-if="loading"><td colspan="8" class="tc muted" style="padding: 32px">加载中…</td></tr>
            </tbody>
          </table>
        </div>

        <div class="between mt16">
          <span class="fs12 muted">显示 {{ items.length ? (page - 1) * pageSize + 1 : 0 }}–{{ (page - 1) * pageSize + items.length }} / 共 {{ total }} 位参与者</span>
          <div class="row" style="gap: 6px">
            <button class="btn sm ghost" :disabled="page <= 1" @click="goPage(page - 1)"><Icon name="right" style="transform: rotate(180deg)" /></button>
            <button class="btn sm primary">{{ page }}</button>
            <span class="fs12 muted" style="padding: 0 6px">/ {{ totalPages }}</span>
            <button class="btn sm ghost" :disabled="page >= totalPages" @click="goPage(page + 1)"><Icon name="right" /></button>
          </div>
        </div>
      </div>
    </main>

    <!-- create / edit modal -->
    <Modal v-model="editorOpen" :title="editing ? '编辑参与者' : '手动建档'" :subtitle="eventName">
      <div class="form-grid">
        <div class="field"><label>姓名 *</label><input v-model="form.name" class="input" placeholder="请输入姓名" /></div>
        <div class="field"><label>编号</label><input v-model="form.code" class="input" placeholder="如 G2024-0001" /></div>
        <div class="field"><label>邮箱</label><input v-model="form.email" class="input" type="email" placeholder="name@lixu.edu.cn" /></div>
        <div class="field"><label>学院</label><input v-model="form.college" class="input" placeholder="如 计算机学院" /></div>
        <div class="field"><label>座位号</label><input v-model="form.seatNo" class="input" placeholder="如 A-01-14" /></div>
        <div class="field"><label>学位 / 项目</label><input v-model="form.program" class="input" placeholder="如 硕士" /></div>
      </div>
      <div class="field"><label>备注</label><textarea v-model="form.note" class="input" rows="2" placeholder="可选备注"></textarea></div>
      <template #footer>
        <button class="btn ghost" @click="editorOpen = false">取消</button>
        <button class="btn primary" :disabled="saving" @click="save">{{ saving ? '保存中…' : '保存' }}</button>
      </template>
    </Modal>

    <!-- delete confirm -->
    <Modal v-model="confirmOpen" title="删除参与者" subtitle="该操作不可撤销">
      <p class="fs14">确定删除参与者 <b>{{ deleting?.name }}</b>（{{ deleting?.code }}）吗？</p>
      <template #footer>
        <button class="btn ghost" @click="confirmOpen = false">取消</button>
        <button class="btn danger" :disabled="deletingBusy" @click="doDelete">{{ deletingBusy ? '删除中…' : '确认删除' }}</button>
      </template>
    </Modal>

    <!-- QR preview -->
    <Modal v-model="qrOpen" title="专属二维码" :subtitle="qrTarget?.name" :width="380">
      <div class="tc">
        <div v-if="qrTarget" class="qr-preview">
          <QrImage :event-id="eventId" :participant-id="qrTarget.id" :size="260" />
        </div>
        <div class="mono fs13 muted mt12">{{ qrTarget?.code }}</div>
        <div class="row mt16" style="gap: 10px; justify-content: center">
          <router-link class="btn ghost sm" :to="`/events/${eventId}/qr-print`"><Icon name="printer" />打印</router-link>
          <router-link class="btn soft sm" :to="`/events/${eventId}/participants/${qrTarget?.id}`">查看档案</router-link>
        </div>
      </div>
    </Modal>
  </AppShell>
</template>

<style scoped>
.import-card {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 28px;
  align-items: start;
  background: linear-gradient(120deg, #fbf3e1, #f6eeda);
  border: 1px solid var(--gold-soft);
  border-radius: var(--r-lg);
  padding: 24px 26px;
  position: relative;
  overflow: hidden;
}
.im-stats {
  display: flex;
  gap: 26px;
}
.im-stat .n {
  font-family: var(--serif);
  font-size: 26px;
  line-height: 1;
}
.im-stat .l {
  font-size: 11.5px;
  color: var(--muted);
  margin-top: 5px;
}
.form-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}
.form-grid .field {
  margin-bottom: 14px;
}
.qr-preview {
  display: inline-flex;
  padding: 10px;
  background: #fff;
  border-radius: 14px;
  box-shadow: var(--sh-sm);
}
.demo-tag {
  font-size: 10px;
  font-weight: 600;
  color: var(--gold-ink);
  background: var(--gold-wash);
  border-radius: 5px;
  padding: 1px 6px;
  letter-spacing: 0.3px;
}
.btn.danger {
  color: var(--red);
}
@media (max-width: 820px) {
  .import-card {
    grid-template-columns: 1fr;
  }
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
