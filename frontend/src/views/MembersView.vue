<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import Modal from '../components/Modal.vue';
import { memberApi } from '../api/client';
import type { Member } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { avatarClass, fmtDate, initials } from '../utils/format';

const route = useRoute();
const eventId = computed(() => route.params.eventId as string);

const members = ref<Member[]>([]);
const loading = ref(true);
const search = ref('');

const showAdd = ref(false);
const form = reactive({ userId: '', roleCode: 'ENTRY_STAFF' });
const saving = ref(false);

const roles = [
  { code: 'TENANT_ADMIN', label: '运营管理员', icon: 'shield', desc: '全部功能与审批权限' },
  { code: 'ENTRY_STAFF', label: '签到工作人员', icon: 'scan', desc: '签到台与参与者查询' },
  { code: 'STAGE_STAFF', label: '舞台工作人员', icon: 'mic', desc: '舞台控制与叫号' },
  { code: 'DISPLAY', label: '大屏设备', icon: 'monitor', desc: '仅大屏展示' },
];

const roleLabels: Record<string, string> = {
  TENANT_ADMIN: '运营管理员',
  ENTRY_STAFF: '签到工作人员',
  STAGE_STAFF: '舞台工作人员',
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
  { cap: '参与者查询', roles: ['TENANT_ADMIN', 'ENTRY_STAFF', 'STAGE_STAFF', 'DISPLAY'] },
  { cap: '现场签到', roles: ['TENANT_ADMIN', 'ENTRY_STAFF'] },
  { cap: '舞台叫号 / 控制', roles: ['TENANT_ADMIN', 'STAGE_STAFF'] },
  { cap: '重扫审批', roles: ['TENANT_ADMIN'] },
  { cap: '名册与成员管理', roles: ['TENANT_ADMIN'] },
  { cap: '审计日志', roles: ['TENANT_ADMIN'] },
];

async function load() {
  loading.value = true;
  try {
    members.value = await memberApi.list(eventId.value);
  } catch (e) {
    members.value = [];
    toastError(e);
  } finally {
    loading.value = false;
  }
}

function openAdd() {
  form.userId = '';
  form.roleCode = 'ENTRY_STAFF';
  showAdd.value = true;
}

async function submit() {
  if (!form.userId.trim()) {
    toast.warn('请填写用户 ID');
    return;
  }
  saving.value = true;
  try {
    await memberApi.add(eventId.value, { userId: form.userId.trim(), roleCode: form.roleCode });
    toast.success('已添加成员');
    showAdd.value = false;
    await load();
  } catch (e) {
    toastError(e);
  } finally {
    saving.value = false;
  }
}

async function remove(m: Member) {
  if (!confirm(`确定移除成员 ${m.displayName}（${roleLabels[m.roleCode] || m.roleCode}）？`)) return;
  try {
    await memberApi.remove(eventId.value, m.userId, m.roleCode);
    toast.success('已移除成员');
    await load();
  } catch (e) {
    toastError(e);
  }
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
          <p>管理可访问本活动的成员账号与角色权限。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost"><Icon name="download" />导出成员</button>
          <button class="btn gold" @click="openAdd"><Icon name="plus" />邀请成员</button>
        </div>
      </div>

      <div class="grid g4">
        <div v-for="r in roles" :key="r.code" class="card pad role-card">
          <div class="rc-ico"><Icon :name="r.icon" /></div>
          <div class="grow">
            <div class="fw6">{{ r.label }}</div>
            <div class="fs12 muted mt4">{{ r.desc }}</div>
          </div>
          <div class="rc-count">{{ counts[r.code] || 0 }}</div>
        </div>
      </div>

      <div class="card pad mt24">
        <div class="sec-head" style="margin-bottom: 12px">
          <div><div class="sec-title">成员列表</div><div class="sec-sub">共 {{ members.length }} 名成员</div></div>
          <div class="searchbox" style="width: 240px"><Icon name="search" /><input v-model="search" placeholder="搜索成员…" /></div>
        </div>

        <div class="table-wrap">
          <table class="tbl">
            <thead>
              <tr><th>成员</th><th>角色</th><th>授权范围</th><th>授权时间</th><th>状态</th><th style="text-align: right">操作</th></tr>
            </thead>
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
                <td style="text-align: right">
                  <button class="btn ghost sm" @click="remove(m)"><Icon name="trash" />移除</button>
                </td>
              </tr>
              <tr v-if="!filtered.length && !loading">
                <td colspan="6" class="fs13 muted" style="text-align: center; padding: 36px 0">暂无成员数据</td>
              </tr>
              <tr v-if="loading">
                <td colspan="6" class="fs13 muted" style="text-align: center; padding: 36px 0">加载中…</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>

      <div class="card pad mt24">
        <div class="sec-head" style="margin-bottom: 12px"><div class="sec-title">角色权限矩阵</div></div>
        <div class="table-wrap">
          <table class="tbl mx">
            <thead>
              <tr><th>能力</th><th v-for="r in roles" :key="r.code" style="text-align: center">{{ r.label }}</th></tr>
            </thead>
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

    <Modal v-model="showAdd" title="邀请成员" subtitle="为成员授予本活动的角色权限">
      <div class="field"><label>用户 ID</label><input v-model="form.userId" class="input" placeholder="请输入用户 ID" /></div>
      <div class="field mt16">
        <label>角色</label>
        <select v-model="form.roleCode" class="input">
          <option v-for="r in roles" :key="r.code" :value="r.code">{{ r.label }}</option>
        </select>
      </div>
      <template #footer>
        <button class="btn ghost" @click="showAdd = false">取消</button>
        <button class="btn gold" :disabled="saving" @click="submit">{{ saving ? '提交中…' : '确认邀请' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.role-card {
  display: flex;
  align-items: center;
  gap: 14px;
}
.rc-ico {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  background: #f3ece0;
  color: var(--gold-ink);
  flex: 0 0 42px;
}
.rc-count {
  font-family: var(--serif);
  font-size: 26px;
  color: var(--ink);
}
.mx .yes {
  color: #3c6a4b;
  width: 18px;
  height: 18px;
}
.mx .no {
  color: #c7c1b5;
  width: 16px;
  height: 16px;
}
</style>
