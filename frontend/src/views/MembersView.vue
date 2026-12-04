<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import Modal from '../components/Modal.vue';
import { memberApi } from '../api/client';
import type { Member, StaffCandidate, StaffCreateResult } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { avatarClass, fmtDate, initials } from '../utils/format';

const route = useRoute();
const eventId = useEventId();

const members = ref<Member[]>([]);
const loading = ref(true);
const search = ref('');

const showAdd = ref(false);
const mode = ref<'existing' | 'new'>('existing');
const form = reactive({ userId: '', displayName: '', username: '', password: '', roleCode: 'ENTRY_STAFF' });
const candidateSearch = ref('');
const candidates = ref<StaffCandidate[]>([]);
const candidateLoading = ref(false);
const saving = ref(false);
const createdCredential = ref<StaffCreateResult | null>(null);

const roles = [
  { code: 'ENTRY_STAFF', label: '签到工作人员', icon: 'scan', desc: '签到台与参与者查询' },
  { code: 'QUEUE_STAFF', label: '队列工作人员', icon: 'list', desc: '入队、队列调整与移出' },
  { code: 'STAGE_STAFF', label: '舞台工作人员', icon: 'mic', desc: '舞台控制与叫号' },
];

const roleLabels: Record<string, string> = {
  ENTRY_STAFF: '签到工作人员',
  QUEUE_STAFF: '队列工作人员',
  STAGE_STAFF: '舞台工作人员',
  TENANT_ADMIN: '运营管理员',
  DISPLAY: '大屏设备',
};

const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  if (!q) return members.value;
  return members.value.filter((m) => m.displayName.toLowerCase().includes(q) || m.username.toLowerCase().includes(q));
});

const counts = computed(() => {
  const c: Record<string, number> = {};
  for (const m of members.value) c[m.roleCode] = (c[m.roleCode] || 0) + 1;
  return c;
});

const matrix = [
  { cap: '参与者查询', roles: ['ENTRY_STAFF', 'QUEUE_STAFF', 'STAGE_STAFF'] },
  { cap: '现场签到', roles: ['ENTRY_STAFF'] },
  { cap: '入队 / 队列调整', roles: ['QUEUE_STAFF', 'STAGE_STAFF'] },
  { cap: '舞台叫号 / 控制', roles: ['STAGE_STAFF'] },
  { cap: '重扫审批', roles: ['TENANT_ADMIN'] },
  { cap: '名册与成员管理', roles: ['TENANT_ADMIN'] },
];

async function load() {
  loading.value = true;
  try { members.value = await memberApi.list(eventId.value); }
  catch (e) { members.value = []; toastError(e); }
  finally { loading.value = false; }
}

async function loadCandidates() {
  candidateLoading.value = true;
  try { candidates.value = await memberApi.candidates(eventId.value, candidateSearch.value); }
  catch (e) { candidates.value = []; toastError(e); }
  finally { candidateLoading.value = false; }
}
watch(candidateSearch, () => { if (showAdd.value && mode.value === 'existing') loadCandidates(); });

function openAdd() {
  Object.assign(form, { userId: '', displayName: '', username: '', password: '', roleCode: 'ENTRY_STAFF' });
  candidateSearch.value = '';
  createdCredential.value = null;
  mode.value = 'existing';
  showAdd.value = true;
  loadCandidates();
}

async function submit() {
  saving.value = true;
  try {
    if (mode.value === 'existing') {
      if (!form.userId) { toast.warn('请选择工作人员账号'); return; }
      await memberApi.add(eventId.value, { userId: form.userId, roleCode: form.roleCode });
      toast.success('已授予活动角色');
      showAdd.value = false;
    } else {
      if (!form.displayName.trim()) { toast.warn('请填写工作人员姓名'); return; }
      createdCredential.value = await memberApi.createStaff(eventId.value, {
        displayName: form.displayName.trim(),
        username: form.username.trim() || undefined,
        password: form.password || undefined,
        roleCode: form.roleCode,
      });
      toast.success('工作人员账号与活动角色已创建');
    }
    await load();
    if (mode.value === 'existing') showAdd.value = false;
  } catch (e) { toastError(e); }
  finally { saving.value = false; }
}

async function remove(m: Member) {
  if (!confirm(`确定移除成员 ${m.displayName}（${roleLabels[m.roleCode] || m.roleCode}）？`)) return;
  try {
    await memberApi.remove(eventId.value, m.userId, m.roleCode);
    toast.success('已移除成员');
    await load();
  } catch (e) { toastError(e); }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="运营管理 / 成员与权限" active-key="members">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Members · 成员与权限</div>
          <h2>成员与权限管理</h2>
          <p>从本院校已有工作人员中选择，或直接新建工作人员账号并授予活动角色。</p>
        </div>
        <div class="head-actions">
          <button class="btn gold" @click="openAdd"><Icon name="plus" />添加工作人员</button>
        </div>
      </div>

      <div class="grid g4">
        <div v-for="r in roles" :key="r.code" class="card pad role-card">
          <div class="rc-ico"><Icon :name="r.icon" /></div>
          <div class="grow"><div class="fw6">{{ r.label }}</div><div class="fs12 muted mt4">{{ r.desc }}</div></div>
          <div class="rc-count">{{ counts[r.code] || 0 }}</div>
        </div>
        <div class="card pad role-card">
          <div class="rc-ico"><Icon name="monitor" /></div>
          <div class="grow"><div class="fw6">大屏设备</div><div class="fs12 muted mt4">设备凭证，不占工作人员账号</div></div>
          <div class="rc-count">—</div>
        </div>
      </div>

      <div class="card pad mt24">
        <div class="sec-head" style="margin-bottom: 12px">
          <div><div class="sec-title">成员列表</div><div class="sec-sub">共 {{ members.length }} 名成员</div></div>
          <div class="searchbox" style="width: 240px"><Icon name="search" /><input v-model="search" placeholder="搜索成员…" /></div>
        </div>

        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th>成员</th><th>角色</th><th>授权范围</th><th>授权时间</th><th>状态</th><th style="text-align: right">操作</th></tr></thead>
            <tbody>
              <tr v-for="m in filtered" :key="m.userId + m.roleCode">
                <td>
                  <div class="name-cell">
                    <span class="avatar" :class="avatarClass(m.displayName)">{{ initials(m.displayName) }}</span>
                    <div><div class="nm">{{ m.displayName }}</div><div class="sub">@{{ m.username }}</div></div>
                  </div>
                </td>
                <td><span class="pill blue">{{ roleLabels[m.roleCode] || m.roleCode }}</span></td>
                <td class="fs13 muted">本活动</td>
                <td class="fs13 muted">{{ fmtDate(m.grantedAt) }}</td>
                <td><StatusPill :status="m.enabled ? 'ENABLED' : 'DISABLED'" /></td>
                <td style="text-align: right"><button class="btn ghost sm" @click="remove(m)"><Icon name="trash" />移除</button></td>
              </tr>
              <tr v-if="!filtered.length && !loading"><td colspan="6" class="fs13 muted" style="text-align: center; padding: 36px 0">暂无成员数据</td></tr>
              <tr v-if="loading"><td colspan="6" class="fs13 muted" style="text-align: center; padding: 36px 0">加载中…</td></tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="card pad mt24">
        <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">角色权限矩阵</div><div class="sec-sub">TENANT_ADMIN 的权限在活动内隐式拥有，不在成员列表中授予</div></div>
        <div class="table-wrap">
          <table class="tbl mx">
            <thead><tr><th>能力</th><th v-for="r in roles" :key="r.code" style="text-align: center">{{ r.label }}</th></tr></thead>
            <tbody>
              <tr v-for="row in matrix" :key="row.cap">
                <td class="fw6">{{ row.cap }}</td>
                <td v-for="r in roles" :key="r.code" style="text-align: center">
                  <Icon v-if="row.roles.includes(r.code)" name="checkCircle" class="yes" />
                  <Icon v-else name="x" class="no" />
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </main>

    <Modal v-model="showAdd" title="添加工作人员" subtitle="选择已有账号，或新建工作人员账号" wide>
      <div class="tabs">
        <button class="tab" :class="{ on: mode === 'existing' }" @click="mode = 'existing'">选择已有工作人员</button>
        <button class="tab" :class="{ on: mode === 'new' }" @click="mode = 'new'">新建工作人员</button>
      </div>

      <template v-if="mode === 'existing'">
        <div class="field mt16"><label>搜索工作人员</label>
          <div class="searchbox" style="width: 100%"><Icon name="search" /><input v-model="candidateSearch" placeholder="姓名或登录名…" /></div>
        </div>
        <div class="candidate-list">
          <button v-for="c in candidates" :key="c.userId" class="candidate" :class="{ on: form.userId === c.userId }" @click="form.userId = c.userId" type="button">
            <span class="avatar" :class="avatarClass(c.displayName)">{{ initials(c.displayName) }}</span>
            <span class="grow"><b>{{ c.displayName }}</b><span class="sub">@{{ c.username }}<template v-if="c.roles.length"> · 已有 {{ c.roles.map((r: string) => roleLabels[r] || r).join('、') }}</template></span></span>
            <Icon v-if="form.userId === c.userId" name="checkCircle" class="yes" />
          </button>
          <div v-if="!candidates.length" class="fs13 muted" style="padding: 20px; text-align: center">{{ candidateLoading ? '加载中…' : '没有匹配的工作人员账号，请切换到“新建工作人员”' }}</div>
        </div>
      </template>

      <template v-else>
        <div v-if="createdCredential" class="result-banner success" style="margin-bottom: 12px">
          <div><b>工作人员账号已创建，请立即保存</b>
            <div class="fs13" style="margin-top: 6px">登录名：<b>{{ createdCredential.username }}</b> · 初始密码：<b>{{ createdCredential.password }}</b></div>
            <div class="fs12 muted" style="margin-top: 4px">首次登录后必须修改密码。</div>
          </div>
        </div>
        <div class="grid g2 mt16">
          <div class="field"><label>姓名 *</label><input v-model="form.displayName" class="input" placeholder="如 陈老师" /></div>
          <div class="field"><label>登录名</label><input v-model="form.username" class="input" placeholder="留空自动生成" /></div>
        </div>
        <div class="field"><label>初始密码</label><input v-model="form.password" class="input" type="password" placeholder="留空自动生成，仅显示一次" /></div>
      </template>

      <div class="field mt16">
        <label>活动角色</label>
        <select v-model="form.roleCode" class="input">
          <option v-for="r in roles" :key="r.code" :value="r.code">{{ r.label }}</option>
        </select>
      </div>
      <p class="fs12 muted">大屏设备请通过“舞台显示-设备”单独注册，不在此授予。</p>

      <template #footer>
        <button class="btn ghost" @click="showAdd = false">{{ createdCredential ? '关闭' : '取消' }}</button>
        <button v-if="!createdCredential" class="btn gold" :disabled="saving" @click="submit">{{ saving ? '提交中…' : (mode === 'existing' ? '授予角色' : '创建并授权') }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.role-card { display: flex; align-items: center; gap: 14px; }
.rc-ico { width: 42px; height: 42px; border-radius: 12px; display: grid; place-items: center; background: var(--page-bg); color: var(--gold-ink); flex: 0 0 42px; }
.rc-count { font-family: var(--serif); font-size: 26px; color: var(--ink); }
.mx .yes { color: #3c6a4b; width: 18px; height: 18px; }
.mx .no { color: var(--muted-2); width: 16px; height: 16px; }
.tabs { display: flex; gap: 8px; background: var(--page-bg); border-radius: 12px; padding: 4px; }
.tab { flex: 1; border: 0; background: transparent; border-radius: 9px; padding: 10px; cursor: pointer; color: var(--muted); font-size: 13px; }
.tab.on { background: #fff; color: var(--ink); font-weight: 600; box-shadow: 0 2px 8px rgba(0,0,0,.06); }
.candidate-list { max-height: 260px; overflow: auto; display: flex; flex-direction: column; gap: 6px; margin-top: 10px; }
.candidate { display: flex; align-items: center; gap: 10px; border: 1px solid var(--line); background: #fff; border-radius: 12px; padding: 10px; cursor: pointer; text-align: left; }
.candidate.on { border-color: var(--gold); background: var(--accent-soft); }
.candidate .sub { display: block; font-size: 11.5px; color: var(--muted); margin-top: 2px; }
.candidate .yes { color: #3c6a4b; width: 18px; height: 18px; }
</style>
