<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import QrImage from '../components/QrImage.vue';
import StudentAccountPanel from '../components/StudentAccountPanel.vue';
import { fetchAuthorizedBlob, participantApi, studentAccountApi, type ParticipantInput } from '../api/client';
import type { BulkStudentAccountResult, ImportPreviewResult, ImportRow, Participant } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';
import { avatarClass, fmtDateTime, initials } from '../utils/format';

const route = useRoute();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));
const eventName = computed(() => ev.value?.name || '参与者名录');
const isTenantAdmin = computed(() => authState.user?.sysRole === 'TENANT_ADMIN');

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

/* ---------- student accounts from the roster ---------- */
const accountOpen = ref(false);
const accountTarget = ref<Participant | null>(null);
function showAccount(p: Participant) {
  accountTarget.value = p;
  accountOpen.value = true;
}
watch(accountOpen, (open) => { if (!open) load(); });

const bulkOpen = ref(false);
const bulkBusy = ref(false);
const bulkResult = ref<BulkStudentAccountResult | null>(null);
function openBulk() {
  bulkResult.value = null;
  bulkOpen.value = true;
}
async function doBulk() {
  bulkBusy.value = true;
  try {
    const res = await studentAccountApi.bulkIssue(eventId.value, []);
    bulkResult.value = res;
    await load();
    toast.success(res.created ? `已为 ${res.created} 位参与者发放学生账号` : `没有需要新发放的账号，已有 ${res.alreadyIssued} 人`);
  } catch (e) {
    toastError(e);
  } finally {
    bulkBusy.value = false;
  }
}
function credentialText(): string {
  if (!bulkResult.value) return '';
  const lines = ['编号,姓名,学生账号,初始密码,院校编码,登录地址'];
  for (const a of bulkResult.value.accounts) {
    lines.push([a.code, a.name, a.username, a.password, a.tenantCode, a.loginPath].map(csvCell).join(','));
  }
  return lines.join('\r\n');
}
function csvCell(value: string | null | undefined): string {
  const s = String(value ?? '');
  return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
}
async function copyCredentials() {
  const text = credentialText();
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    toast.success('账号密码已复制');
  } catch {
    toast.warn('浏览器不允许自动复制，请下载 CSV');
  }
}
function downloadCredentials() {
  if (!bulkResult.value) return;
  const blob = new Blob(['\uFEFF', credentialText()], { type: 'text/csv;charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = `student-accounts-${eventId.value}.csv`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}
watch(bulkOpen, (open) => { if (!open && !bulkBusy.value) bulkResult.value = null; });

/* ---------- P1-01 batch import / export ---------- */
const importOpen = ref(false);
const importText = ref('');
const preview = ref<ImportPreviewResult | null>(null);
const importBusy = ref(false);
const commitBusy = ref(false);

function splitCsvLine(line: string): string[] {
  const out: string[] = [];
  let cur = '';
  let quoted = false;
  for (let i = 0; i < line.length; i++) {
    const ch = line[i];
    if (quoted) {
      if (ch === '"' && line[i + 1] === '"') { cur += '"'; i++; }
      else if (ch === '"') quoted = false;
      else cur += ch;
    } else if (ch === '"') quoted = true;
    else if (ch === ',') { out.push(cur); cur = ''; }
    else cur += ch;
  }
  out.push(cur);
  return out.map((s) => s.trim());
}

function parseRoster(text: string): ImportRow[] {
  const lines = text.split(/\r?\n/).filter((l) => l.trim());
  if (!lines.length) return [];
  let start = 0;
  const first = splitCsvLine(lines[0]);
  const hasHeader = /编号|code/i.test(first[0] || '');
  if (hasHeader) start = 1;
  const rows: ImportRow[] = [];
  for (let i = start; i < lines.length; i++) {
    const c = splitCsvLine(lines[i]);
    if (!c.some((x) => x)) continue;
    rows.push({ code: c[0], name: c[1], email: c[2], seatNo: c[3], college: c[4], program: c[5], note: c[6] });
  }
  return rows;
}

function openImport() {
  importText.value = '';
  preview.value = null;
  importOpen.value = true;
}

async function doPreview() {
  const rows = parseRoster(importText.value);
  if (!rows.length) { toast.warn('请粘贴 CSV 名册内容'); return; }
  importBusy.value = true;
  try {
    preview.value = await participantApi.importPreview(eventId.value, rows);
    toast.success(`解析 ${preview.value.summary.total} 行，通过 ${preview.value.summary.ok} 行`);
  } catch (e) { toastError(e); }
  finally { importBusy.value = false; }
}

async function doCommit() {
  const rows = parseRoster(importText.value);
  if (!rows.length) return;
  commitBusy.value = true;
  try {
    const res = await participantApi.importCommit(eventId.value, rows);
    toast.success(`已导入 ${res.created} 人${res.skipped ? `，跳过 ${res.skipped} 行` : ''}`);
    if (res.errors.length) preview.value = { ...(preview.value as ImportPreviewResult), rows: res.errors.map((x) => ({ rowNo: x.rowNo, code: x.code, status: 'INVALID', message: x.message })) };
    else importOpen.value = false;
    await load();
  } catch (e) { toastError(e); }
  finally { commitBusy.value = false; }
}

async function downloadCsv() {
  try {
    const url = await fetchAuthorizedBlob(participantApi.exportUrl(eventId.value));
    const a = document.createElement('a');
    a.href = url;
    a.download = `participants-${eventId.value}.csv`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 2000);
  } catch (e) { toastError(e); }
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
          <button v-if="isTenantAdmin" class="btn ghost" @click="openBulk"><Icon name="users" />发放学生账号</button>
          <button v-if="isTenantAdmin" class="btn ghost" @click="openImport"><Icon name="upload" />导入名册</button>
          <button class="btn ghost" @click="downloadCsv"><Icon name="download" />导出 CSV</button>
          <button v-if="isTenantAdmin" class="btn ghost" @click="$router.push(`/events/${eventId}/qr-print`)"><Icon name="qr" />批量出码</button>
          <button v-if="isTenantAdmin" class="btn primary" @click="openCreate"><Icon name="plus" />手动建档</button>
        </div>
      </div>

      <!-- P1-01 import preview -->
      <div v-if="preview" class="import-card mb20">
        <div>
          <div class="row" style="gap: 10px">
            <span class="pill gold"><Icon name="checkCircle" size="13" />预校验已完成</span>
            <span class="fs12 muted">粘贴 CSV 名册</span>
          </div>
          <div class="fw6 mt12" style="font-size: 15px">名册已解析，可确认后批量建档</div>
          <div class="fs12 muted mt4">系统已校验必填项与编号唯一性，确认后将生成参与者档案与二维码。</div>
          <div class="im-stats mt16">
            <div class="im-stat"><div class="n">{{ preview.summary.total }}</div><div class="l">解析行数</div></div>
            <div class="im-stat"><div class="n" style="color: var(--green)">{{ preview.summary.ok }}</div><div class="l">通过</div></div>
            <div class="im-stat"><div class="n" style="color: var(--amber)">{{ preview.summary.warning }}</div><div class="l">警告</div></div>
            <div class="im-stat"><div class="n" style="color: var(--red)">{{ preview.summary.error }}</div><div class="l">错误</div></div>
          </div>
        </div>
        <div class="entry-card" style="background: #fff">
          <div class="between mb8"><b class="fs13">预校验明细</b><a class="link-more" href="#" @click.prevent="preview = null">关闭<Icon name="x" /></a></div>
          <div style="max-height: 180px; overflow: auto">
            <div v-for="r in preview.rows" :key="r.rowNo" class="row" style="gap: 9px; align-items: flex-start; padding: 7px 0; border-bottom: 1px dashed var(--line-2)">
              <span class="pill" :class="r.status === 'OK' ? 'green' : r.status === 'INVALID' ? 'red' : 'gold'">{{ r.status }}</span>
              <div class="fs12 ink2"><b>{{ r.code || '—' }}</b> <span class="muted">{{ r.name }}</span><div v-if="r.message" class="muted">{{ r.message }}</div></div>
            </div>
          </div>
          <div class="row mt12" style="gap: 8px">
            <button class="btn sm ghost grow" @click="preview = null">取消</button>
            <button class="btn sm gold grow" :disabled="commitBusy || !preview.summary.ok" @click="doCommit">{{ commitBusy ? '导入中…' : '确认建档' }}</button>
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
            <thead><tr><th style="width: 38px">#</th><th>姓名 / 编号</th><th>邮箱</th><th>学院</th><th>座位号</th><th>签到状态</th><th>舞台阶段</th><th>学生账号</th><th style="text-align: right">操作</th></tr></thead>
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
                  <span v-if="p.studentUsername" class="pill green mono" style="font-size: 11px">{{ p.studentUsername }}</span>
                  <button v-else-if="isTenantAdmin" class="btn sm ghost" @click="showAccount(p)">未发放</button>
                  <span v-else class="muted fs12">—</span>
                </td>
                <td>
                  <div class="row-actions">
                    <button class="btn sm ghost" title="查看二维码" @click="showQr(p)"><Icon name="qr" /></button>
                    <button v-if="isTenantAdmin" class="btn sm ghost" title="学生账号" @click="showAccount(p)"><Icon name="user" /></button>
                    <button v-if="isTenantAdmin" class="btn sm ghost" @click="openEdit(p)">编辑</button>
                    <router-link class="btn sm ghost" :to="`/events/${eventId}/participants/${p.id}`">详情</router-link>
                    <button v-if="isTenantAdmin" class="btn sm ghost danger" title="删除" @click="askDelete(p)"><Icon name="trash" /></button>
                  </div>
                </td>
              </tr>
              <tr v-if="!items.length && !loading"><td colspan="9" class="tc muted" style="padding: 32px">暂无参与者</td></tr>
              <tr v-if="loading"><td colspan="9" class="tc muted" style="padding: 32px">加载中…</td></tr>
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

    <!-- student account modal for one participant -->
    <Modal v-model="accountOpen" title="学生登录账号" :subtitle="accountTarget?.name" :width="520">
      <StudentAccountPanel v-if="accountTarget" :event-id="eventId" :participant-id="accountTarget.id"
        :code="accountTarget.code" :name="accountTarget.name" />
    </Modal>

    <!-- bulk student-account issuance -->
    <Modal v-model="bulkOpen" title="批量发放学生账号" subtitle="为尚未发放账号的参与者统一生成登录账号与初始密码" :width="760">
      <template v-if="!bulkResult">
        <p class="fs13">系统将为当前活动中<b>所有还没有学生账号</b>的参与者生成独立账号，并自动签发本人二维码。</p>
        <div class="card pad mt16" style="background: var(--gold-wash); border-color: var(--gold-soft)">
          <div class="fw6 fs13">请一次性交接账号密码</div>
          <p class="fs12 muted mt4">初始密码只在发放结果中显示一次，系统不保存明文。请在此处复制或下载 CSV，再随名册一并发送给学生。</p>
        </div>
      </template>
      <template v-else>
        <div class="row" style="gap: 20px; flex-wrap: wrap">
          <span class="pill green">本次发放 {{ bulkResult.created }} 人</span>
          <span class="pill gold">已有账号 {{ bulkResult.alreadyIssued }} 人</span>
          <span v-if="bulkResult.skipped" class="pill">跳过 {{ bulkResult.skipped }} 人</span>
          <span class="fs12 muted">院校编码：<b class="mono">{{ bulkResult.tenantCode }}</b></span>
        </div>
        <div v-if="bulkResult.accounts.length" class="table-wrap mt16" style="max-height: 320px; overflow: auto">
          <table class="tbl" style="min-width: 620px">
            <thead><tr><th>编号</th><th>姓名</th><th>学生账号</th><th>初始密码</th></tr></thead>
            <tbody>
              <tr v-for="a in bulkResult.accounts" :key="a.participantId">
                <td class="mono fs12">{{ a.code }}</td><td>{{ a.name }}</td>
                <td class="mono fs12">{{ a.username }}</td><td class="mono fs12">{{ a.password }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="bulkResult.skippedRows.length" class="mt16">
          <div class="fs12 fw6">未发放 / 跳过</div>
          <div v-for="s in bulkResult.skippedRows" :key="s.participantId" class="fs12 muted mt4">{{ s.code }} {{ s.name }}：{{ s.reason }}</div>
        </div>
      </template>
      <template #footer>
        <template v-if="!bulkResult">
          <button class="btn ghost" :disabled="bulkBusy" @click="bulkOpen = false">取消</button>
          <button class="btn gold" :disabled="bulkBusy" @click="doBulk">{{ bulkBusy ? '发放中…' : '确认批量发放' }}</button>
        </template>
        <template v-else>
          <button class="btn ghost" @click="bulkOpen = false">关闭</button>
          <button class="btn ghost" :disabled="!bulkResult.accounts.length" @click="copyCredentials">复制账号密码</button>
          <button class="btn primary" :disabled="!bulkResult.accounts.length" @click="downloadCredentials">下载 CSV</button>
        </template>
      </template>
    </Modal>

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

    <!-- import modal -->
    <Modal v-model="importOpen" title="批量导入名册" subtitle="粘贴 CSV，先预校验再确认建档" :width="640">
      <div class="field">
        <label>CSV 内容</label>
        <textarea v-model="importText" class="input" rows="10" placeholder="编号,姓名,邮箱,座位号,学院,专业,备注&#10;G2024-0101,张三,zhangsan@demo.example,A-01-01,计算机学院,软件工程,"></textarea>
      </div>
      <p class="fs12 muted">首行表头可选；支持编号/姓名/邮箱/座位号/学院/专业/备注。编号重复或必填缺失会在预校验中标记。</p>
      <template #footer>
        <button class="btn ghost" @click="importOpen = false">取消</button>
        <button class="btn primary" :disabled="importBusy" @click="doPreview">{{ importBusy ? '校验中…' : '预校验' }}</button>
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
          <router-link v-if="isTenantAdmin" class="btn ghost sm" :to="`/events/${eventId}/qr-print`"><Icon name="printer" />打印</router-link>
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
  background: linear-gradient(120deg, var(--accent-soft), var(--paper));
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
