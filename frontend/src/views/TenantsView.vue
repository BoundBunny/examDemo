<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import Modal from '../components/Modal.vue';
import ChartDonut from '../components/ChartDonut.vue';
import { tenantApi } from '../api/client';
import type { PlatformAuditEntry, Tenant, TenantAdmin, TenantAdminResult } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { fmtDate } from '../utils/format';

const tenants = ref<Tenant[]>([]);
const loading = ref(true);
const search = ref('');

const planTone: Record<string, string> = { ENTERPRISE: 'gold', PRO: 'navy', BASIC: 'gray', FREE: 'gray' };
const planLabel: Record<string, string> = { ENTERPRISE: '旗舰版', PRO: '专业版', BASIC: '基础版', FREE: '免费版' };

const filtered = computed(() => {
  const q = search.value.trim().toLowerCase();
  if (!q) return tenants.value;
  return tenants.value.filter((t) => t.name.toLowerCase().includes(q) || t.code.toLowerCase().includes(q));
});

const stats = computed(() => ({
  total: tenants.value.length,
  active: tenants.value.filter((t) => t.status === 'ACTIVE').length,
  events: tenants.value.reduce((s, t) => s + (t.eventCount || 0), 0),
  users: tenants.value.reduce((s, t) => s + (t.userCount || 0), 0),
}));

const planDistribution = computed(() => {
  const palette: Record<string, string> = { ENTERPRISE: 'var(--accent)', PRO: '#3B5878', BASIC: '#9AA7AE', FREE: 'var(--muted-2)' };
  const counts = new Map<string, number>();
  for (const t of tenants.value) counts.set(t.plan, (counts.get(t.plan) || 0) + 1);
  return Array.from(counts.entries()).map(([plan, count]) => ({
    value: count,
    color: palette[plan] || '#9AA7AE',
    label: planLabel[plan] || plan,
  }));
});

async function load() {
  loading.value = true;
  try {
    tenants.value = await tenantApi.list();
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}

/* ------------------------------- create tenant ------------------------------ */
const showCreate = ref(false);
const creating = ref(false);
const createForm = reactive({
  code: '', name: '', contactName: '', contactEmail: '', contactPhone: '', plan: 'STANDARD',
  adminUsername: '', adminDisplayName: '', adminPassword: '',
});
const createdCredential = ref<TenantAdminResult | null>(null);

function openCreate() {
  Object.assign(createForm, {
    code: '', name: '', contactName: '', contactEmail: '', contactPhone: '', plan: 'STANDARD',
    adminUsername: '', adminDisplayName: '', adminPassword: '',
  });
  createdCredential.value = null;
  showCreate.value = true;
}

async function submitTenant() {
  if (!createForm.code.trim() || !createForm.name.trim()) { toast.warn('请填写院校编码与名称'); return; }
  creating.value = true;
  try {
    const tenant = await tenantApi.create({
      code: createForm.code.trim(), name: createForm.name.trim(),
      contactName: createForm.contactName || undefined, contactEmail: createForm.contactEmail || undefined,
      contactPhone: createForm.contactPhone || undefined, plan: createForm.plan,
    });
    if (createForm.adminUsername.trim() || createForm.adminDisplayName.trim() || createForm.adminPassword) {
      const admin = await tenantApi.createAdmin(tenant.id, {
        username: createForm.adminUsername.trim() || undefined,
        displayName: createForm.adminDisplayName.trim() || undefined,
        password: createForm.adminPassword || undefined,
      });
      createdCredential.value = admin;
      toast.success('租户与租户管理员已创建');
    } else {
      toast.success('租户已创建');
      showCreate.value = false;
    }
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    creating.value = false;
  }
}

/* ---------------------------- tenant administrators ------------------------- */
const adminTarget = ref<Tenant | null>(null);
const admins = ref<TenantAdmin[]>([]);
const adminLoading = ref(false);
const adminForm = reactive({ username: '', displayName: '', password: '' });
const adminSaving = ref(false);
const lastAdminCredential = ref<TenantAdminResult | null>(null);

async function openAdmins(t: Tenant) {
  adminTarget.value = t;
  lastAdminCredential.value = null;
  Object.assign(adminForm, { username: '', displayName: '', password: '' });
  await loadAdmins();
}
async function loadAdmins() {
  if (!adminTarget.value) return;
  adminLoading.value = true;
  try { admins.value = await tenantApi.admins(adminTarget.value.id); }
  catch (e) { admins.value = []; toastError(e); }
  finally { adminLoading.value = false; }
}
async function submitAdmin() {
  if (!adminTarget.value) return;
  adminSaving.value = true;
  try {
    lastAdminCredential.value = await tenantApi.createAdmin(adminTarget.value.id, {
      username: adminForm.username.trim() || undefined,
      displayName: adminForm.displayName.trim() || undefined,
      password: adminForm.password || undefined,
    });
    Object.assign(adminForm, { username: '', displayName: '', password: '' });
    toast.success('租户管理员已创建');
    await loadAdmins();
    await load();
  } catch (e) { toastError(e); }
  finally { adminSaving.value = false; }
}

async function resetPassword(a: TenantAdmin) {
  if (!adminTarget.value) return;
  if (!window.confirm(`确定为「${a.displayName}」生成新的初始密码？旧密码将立即失效。`)) return;
  try {
    lastAdminCredential.value = await tenantApi.resetAdminPassword(adminTarget.value.id, a.id);
    toast.success('已重置密码');
    await loadAdmins();
  } catch (e) { toastError(e); }
}

/* --------------------------------- delete tenant ---------------------------- */
const deleteTarget = ref<Tenant | null>(null);
const deleting = ref(false);
function openDelete(t: Tenant) { deleteTarget.value = t; }
async function confirmDelete() {
  if (!deleteTarget.value) return;
  deleting.value = true;
  try {
    const res = await tenantApi.remove(deleteTarget.value.id);
    toast.success(`租户已删除（停用 ${res.disabledUsers} 个账号，归档 ${res.archivedEvents} 场活动）`);
    deleteTarget.value = null;
    await load();
  } catch (e) { toastError(e); }
  finally { deleting.value = false; }
}

/* --------------------------------- platform audit --------------------------- */
const showAudit = ref(false);
const auditRows = ref<PlatformAuditEntry[]>([]);
const auditLoading = ref(false);
async function openAudit() {
  showAudit.value = true;
  auditLoading.value = true;
  try { auditRows.value = await tenantApi.audit(100); }
  catch (e) { auditRows.value = []; toastError(e); }
  finally { auditLoading.value = false; }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="平台 / 租户管理" active-key="tenants">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Platform · 租户管理</div>
          <h2>租户管理</h2>
          <p>平台负责创建院校租户、指定租户管理员，并审视平台级变更；不直接介入活动现场业务。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost" @click="openAudit"><Icon name="shield" />平台审计</button>
          <button class="btn gold" @click="openCreate"><Icon name="plus" />新建租户</button>
        </div>
      </div>

      <div class="grid g4">
        <div class="card pad stat-card"><div class="fs12 muted">租户总数</div><div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.total }}</div></div>
        <div class="card pad stat-card"><div class="fs12 muted">活跃租户</div><div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.active }}</div></div>
        <div class="card pad stat-card"><div class="fs12 muted">活动总数</div><div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.events }}</div></div>
        <div class="card pad stat-card"><div class="fs12 muted">账户总数</div><div class="serif-num" style="font-size: 30px; margin-top: 6px">{{ stats.users }}</div></div>
      </div>

      <div class="grid mt24" style="grid-template-columns: 1.9fr 1fr; align-items: start">
        <div class="card pad">
          <div class="sec-head" style="margin-bottom: 12px">
            <div><div class="sec-title">租户列表</div><div class="sec-sub">共 {{ tenants.length }} 个租户</div></div>
            <div class="searchbox" style="width: 230px"><Icon name="search" /><input v-model="search" placeholder="搜索租户…" /></div>
          </div>
          <div class="table-wrap">
            <table class="tbl">
              <thead>
                <tr><th>租户</th><th>方案</th><th>租户管理员</th><th>活动 / 账户</th><th>有效期</th><th>状态</th><th style="text-align: right">操作</th></tr>
              </thead>
              <tbody>
                <tr v-for="t in filtered" :key="t.id">
                  <td>
                    <div class="tname">
                      <span class="tlogo">{{ t.name.slice(0, 1) }}</span>
                      <div><div class="nm">{{ t.name }}</div><div class="sub">{{ t.code }} · {{ t.contactName || '未填联系人' }}</div></div>
                    </div>
                  </td>
                  <td><span class="pill" :class="planTone[t.plan] || 'gray'">{{ planLabel[t.plan] || t.plan }}</span></td>
                  <td class="fs13">
                    <template v-if="t.adminUsername"><b>{{ t.adminDisplayName || '管理员' }}</b><div class="sub">@{{ t.adminUsername }}</div></template>
                    <span v-else class="muted">未设置</span>
                  </td>
                  <td class="fs13 muted">{{ t.eventCount }} 活动 · {{ t.userCount }} 账户</td>
                  <td class="fs13 muted">{{ fmtDate(t.expiresAt) }}</td>
                  <td><StatusPill :status="t.status" /></td>
                  <td style="text-align: right">
                    <div style="display: flex; gap: 8px; justify-content: flex-end">
                      <button class="btn ghost sm" @click="openAdmins(t)"><Icon name="shield" />管理员</button>
                      <button class="btn danger sm" @click="openDelete(t)"><Icon name="trash" />删除</button>
                    </div>
                  </td>
                </tr>
                <tr v-if="!filtered.length">
                  <td colspan="7" class="fs13 muted" style="text-align: center; padding: 36px 0">{{ loading ? '加载中…' : '暂无租户数据' }}</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 8px"><div class="sec-title">方案分布</div></div>
            <ChartDonut :segments="planDistribution" :center="String(stats.total)" csub="租户" />
            <div class="legend" style="margin-top: 8px">
              <div v-for="s in planDistribution" :key="s.label" class="lg">
                <span class="dot" :style="{ background: s.color }"></span>{{ s.label }}<b>{{ s.value }}</b>
              </div>
            </div>
          </div>
          <div class="card pad">
            <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">平台边界</div></div>
            <div class="fs13 muted" style="line-height: 1.8">
              平台管理员（PLATFORM_ADMIN）只负责租户与租户管理员；<br />
              学生账号、成员与活动角色由租户管理员管理；<br />
              平台审计记录租户创建、管理员创建等平台级动作。
            </div>
          </div>
        </div>
      </div>
    </main>

    <Modal v-model="showCreate" title="新建租户" subtitle="同时可创建首位租户管理员" wide>
      <div class="grid g2">
        <div class="field"><label>院校编码 *</label><input v-model="createForm.code" class="input" placeholder="如 pku" /></div>
        <div class="field"><label>院校名称 *</label><input v-model="createForm.name" class="input" placeholder="如 北京大学" /></div>
        <div class="field"><label>联系人</label><input v-model="createForm.contactName" class="input" /></div>
        <div class="field"><label>联系电话</label><input v-model="createForm.contactPhone" class="input" /></div>
        <div class="field"><label>联系邮箱</label><input v-model="createForm.contactEmail" class="input" /></div>
        <div class="field"><label>套餐</label>
          <select v-model="createForm.plan" class="input">
            <option value="STANDARD">标准版</option><option value="PRO">专业版</option><option value="ENTERPRISE">旗舰版</option>
          </select>
        </div>
      </div>
      <div class="divider">首位租户管理员（可留空，之后再建）</div>
      <div class="grid g2">
        <div class="field"><label>管理员姓名</label><input v-model="createForm.adminDisplayName" class="input" placeholder="如 张主任" /></div>
        <div class="field"><label>登录名</label><input v-model="createForm.adminUsername" class="input" placeholder="留空自动生成 admin@院校编码" /></div>
      </div>
      <div class="field"><label>初始密码</label><input v-model="createForm.adminPassword" class="input" type="password" placeholder="留空自动生成；平台管理员可随时在该租户管理员列表中查看" /></div>

      <div v-if="createdCredential" class="result-banner success" style="margin-top: 12px">
        <div>
          <b>管理员账号已创建</b>
          <div class="fs13" style="margin-top: 6px">登录名：<b>{{ createdCredential.username }}</b> · 初始密码：<b>{{ createdCredential.password }}</b></div>
          <div class="fs12 muted" style="margin-top: 4px">该密码已加密保存，可在“管理员”列表中随时查看或重置。</div>
        </div>
      </div>
      <template #footer>
        <button class="btn ghost" @click="showCreate = false">{{ createdCredential ? '关闭' : '取消' }}</button>
        <button v-if="!createdCredential" class="btn gold" :disabled="creating" @click="submitTenant">{{ creating ? '创建中…' : '创建租户' }}</button>
      </template>
    </Modal>

    <Modal v-model="showAudit" title="平台审计" subtitle="租户与管理员变更记录" wide>
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>时间</th><th>动作</th><th>租户</th><th>操作人</th><th>结果</th></tr></thead>
          <tbody>
            <tr v-for="a in auditRows" :key="a.id">
              <td class="fs13 muted">{{ fmtDate(a.createdAt) }}</td>
              <td class="fs13">{{ a.action }}</td>
              <td class="fs13">{{ a.tenantName || '—' }}</td>
              <td class="fs13">{{ a.actorName }}</td>
              <td class="fs13">{{ a.outcome === 'SUCCESS' ? '成功' : a.outcome }}</td>
            </tr>
            <tr v-if="!auditRows.length"><td colspan="5" class="fs13 muted" style="text-align:center;padding:28px">{{ auditLoading ? '加载中…' : '暂无审计记录' }}</td></tr>
          </tbody>
        </table>
      </div>
    </Modal>

    <Modal :model-value="!!adminTarget" title="租户管理员" :subtitle="adminTarget ? `${adminTarget.name} · 账号管理` : ''" wide @update:model-value="(v:boolean) => { if (!v) adminTarget = null }">
      <div v-if="lastAdminCredential" class="result-banner success" style="margin-bottom: 14px">
        <div><b>管理员密码已更新</b>
          <div class="fs13" style="margin-top: 6px">登录名：<b>{{ lastAdminCredential.username }}</b> · 初始密码：<b>{{ lastAdminCredential.password }}</b></div>
          <div class="fs12 muted" style="margin-top: 4px">平台管理员可在下方列表随时查看该密码；首次登录仍需修改密码。</div>
        </div>
      </div>
      <div class="table-wrap">
        <table class="tbl">
          <thead><tr><th>管理员</th><th>登录名</th><th>初始密码</th><th>状态</th><th>最近登录</th><th style="text-align:right">操作</th></tr></thead>
          <tbody>
            <tr v-for="a in admins" :key="a.id">
              <td class="fs13">{{ a.displayName }}</td>
              <td class="fs13">@{{ a.username }}</td>
              <td class="fs13">
                <code v-if="a.password" class="password-value">{{ a.password }}</code>
                <span v-else class="muted">历史账号暂未保存</span>
              </td>
              <td><StatusPill :status="a.status === 1 ? 'ENABLED' : 'DISABLED'" /></td>
              <td class="fs13 muted">{{ fmtDate(a.lastLoginAt) }}</td>
              <td style="text-align:right"><button class="btn ghost sm" @click="resetPassword(a)">重置密码</button></td>
            </tr>
            <tr v-if="!admins.length"><td colspan="6" class="fs13 muted" style="text-align:center;padding:24px">{{ adminLoading ? '加载中…' : '尚未创建租户管理员' }}</td></tr>
          </tbody>
        </table>
      </div>
      <div class="divider">新增租户管理员</div>
      <div class="grid g2">
        <div class="field"><label>姓名</label><input v-model="adminForm.displayName" class="input" placeholder="如 李主任" /></div>
        <div class="field"><label>登录名</label><input v-model="adminForm.username" class="input" placeholder="留空自动生成" /></div>
      </div>
      <div class="field"><label>初始密码</label><input v-model="adminForm.password" class="input" type="password" placeholder="留空自动生成" /></div>
      <template #footer>
        <button class="btn ghost" @click="adminTarget = null">关闭</button>
        <button class="btn gold" :disabled="adminSaving" @click="submitAdmin">{{ adminSaving ? '创建中…' : '创建管理员' }}</button>
      </template>
    </Modal>

    <Modal :model-value="!!deleteTarget" title="删除租户" subtitle="该操作会立即停用该租户下的全部账号与活动" @update:model-value="(v:boolean) => { if (!v) deleteTarget = null }">
      <div v-if="deleteTarget" class="fs14" style="line-height:1.8">
        <p>确定删除租户 <b>{{ deleteTarget.name }}</b>（{{ deleteTarget.code }}）？</p>
        <p class="muted fs13">将停用 {{ deleteTarget.userCount }} 个账号并归档 {{ deleteTarget.eventCount }} 场活动。数据会保留在平台审计中，但该租户将无法再登录或访问。</p>
      </div>
      <template #footer>
        <button class="btn ghost" @click="deleteTarget = null">取消</button>
        <button class="btn danger" :disabled="deleting" @click="confirmDelete">{{ deleting ? '删除中…' : '确认删除' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.stat-card { background: #fff; }
.tname { display: flex; align-items: center; gap: 12px; }
.tlogo { width: 36px; height: 36px; border-radius: 10px; display: grid; place-items: center; background: linear-gradient(135deg, var(--accent), var(--accent)); color: #fff; font-family: var(--serif); font-size: 18px; flex: 0 0 36px; }
.tname .nm { font-weight: 600; }
.tname .sub { font-size: 11.5px; color: var(--muted); margin-top: 2px; }
.divider { margin: 18px 0 14px; padding-top: 14px; border-top: 1px dashed var(--line); font-size: 12px; color: var(--muted); }
.password-value { font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 12.5px; background: var(--paper); padding: 3px 8px; border-radius: 6px; color: var(--navy); }
</style>
