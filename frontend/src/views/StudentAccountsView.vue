<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import StatusPill from '../components/StatusPill.vue';
import Icon from '../components/Icon.vue';
import Modal from '../components/Modal.vue';
import { studentAccountApi } from '../api/client';
import type { Paged, StudentAccountRow } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { fmtDate } from '../utils/format';

const route = useRoute();
const eventId = useEventId();

const rows = ref<StudentAccountRow[]>([]);
const total = ref(0);
const page = ref(1);
const pageSize = 20;
const search = ref('');
const loading = ref(true);

const showReset = ref(false);
const target = ref<StudentAccountRow | null>(null);
const resetPassword = ref('');
const saving = ref(false);
const credential = ref<{ username: string; password: string } | null>(null);

async function load() {
  loading.value = true;
  try {
    const result: Paged<StudentAccountRow> = await studentAccountApi.list(eventId.value, {
      search: search.value, page: page.value, pageSize,
    });
    rows.value = result.items;
    total.value = result.total;
  } catch (e) {
    rows.value = [];
    total.value = 0;
    toastError(e);
  } finally {
    loading.value = false;
  }
}

function doSearch() { page.value = 1; void load(); }
function prevPage() { if (page.value > 1) { page.value--; void load(); } }
function nextPage() { if (page.value * pageSize < total.value) { page.value++; void load(); } }

function openReset(row: StudentAccountRow) {
  target.value = row;
  resetPassword.value = '';
  credential.value = null;
  showReset.value = true;
}

async function submitReset() {
  if (!target.value) return;
  saving.value = true;
  try {
    const result = await studentAccountApi.resetPassword(
      eventId.value, target.value.participantId, resetPassword.value || undefined);
    credential.value = { username: result.username, password: result.password };
    toast.success('密码已重置，请立即转交学生');
    await load();
  } catch (e) { toastError(e); }
  finally { saving.value = false; }
}

async function toggle(row: StudentAccountRow) {
  const enabling = row.status !== 1;
  if (!confirm(`确定${enabling ? '启用' : '停用'}学生账号 @${row.username}？`)) return;
  try {
    if (enabling) await studentAccountApi.enable(eventId.value, row.participantId);
    else await studentAccountApi.disable(eventId.value, row.participantId);
    toast.success(enabling ? '账号已启用' : '账号已停用');
    await load();
  } catch (e) { toastError(e); }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="运营管理 / 学生账号" active-key="student-accounts">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Student accounts · 学生账号</div>
          <h2>学生账号管理</h2>
          <p>查看已发放的学生账号、重置密码或停用账号；初始密码仅在发放或重置时显示一次。</p>
        </div>
        <div class="head-actions">
          <router-link class="btn ghost" :to="`/events/${eventId}/participants`"><Icon name="users" />去名册发放</router-link>
        </div>
      </div>

      <div class="card pad">
        <div class="sec-head" style="margin-bottom: 12px">
          <div><div class="sec-title">账号列表</div><div class="sec-sub">共 {{ total }} 个已发放账号</div></div>
          <div class="searchbox" style="width: 260px">
            <Icon name="search" />
            <input v-model="search" placeholder="姓名 / 编号 / 登录名…" @keyup.enter="doSearch" />
          </div>
        </div>

        <div class="table-wrap">
          <table class="tbl">
            <thead><tr><th>学生</th><th>登录名</th><th>状态</th><th>首次登录改密</th><th>最近登录</th><th>发放时间</th><th style="text-align: right">操作</th></tr></thead>
            <tbody>
              <tr v-for="r in rows" :key="r.participantId">
                <td>
                  <div class="name-cell"><div><div class="nm">{{ r.name }}</div><div class="sub">{{ r.code }}</div></div></div>
                </td>
                <td class="fs13">@{{ r.username }}</td>
                <td><StatusPill :status="r.status === 1 ? 'ENABLED' : 'DISABLED'" /></td>
                <td class="fs13 muted">{{ r.mustChangePassword ? '待修改' : '已修改' }}</td>
                <td class="fs13 muted">{{ r.lastLoginAt ? fmtDate(r.lastLoginAt) : '从未登录' }}</td>
                <td class="fs13 muted">{{ r.issuedAt ? fmtDate(r.issuedAt) : '—' }}</td>
                <td style="text-align: right; white-space: nowrap">
                  <button class="btn ghost sm" @click="openReset(r)"><Icon name="refresh" />重置密码</button>
                  <button class="btn ghost sm" @click="toggle(r)"><Icon :name="r.status === 1 ? 'x' : 'checkCircle'" />{{ r.status === 1 ? '停用' : '启用' }}</button>
                </td>
              </tr>
              <tr v-if="!rows.length && !loading"><td colspan="7" class="fs13 muted" style="text-align: center; padding: 36px 0">暂无学生账号；请到参与者名录批量发放</td></tr>
              <tr v-if="loading"><td colspan="7" class="fs13 muted" style="text-align: center; padding: 36px 0">加载中…</td></tr>
            </tbody>
          </table>
        </div>

        <div class="pager">
          <span class="fs13 muted">第 {{ page }} 页 · 共 {{ total }} 条</span>
          <div class="row gap8">
            <button class="btn ghost sm" :disabled="page <= 1" @click="prevPage">上一页</button>
            <button class="btn ghost sm" :disabled="page * pageSize >= total" @click="nextPage">下一页</button>
          </div>
        </div>
      </div>
    </main>

    <Modal v-model="showReset" title="重置学生密码" :subtitle="target ? `${target.name} · @${target.username}` : ''">
      <div v-if="credential" class="result-banner success">
        <div><b>新密码已生成，请立即转交学生</b>
          <div class="fs13" style="margin-top: 6px">登录名：<b>{{ credential.username }}</b> · 新密码：<b>{{ credential.password }}</b></div>
          <div class="fs12 muted" style="margin-top: 4px">学生首次登录后必须修改密码。</div>
        </div>
      </div>
      <div v-else class="field">
        <label>新密码（留空自动生成）</label>
        <input v-model="resetPassword" class="input" type="password" placeholder="8-72 位；留空则随机生成" />
      </div>
      <template #footer>
        <button class="btn ghost" @click="showReset = false">{{ credential ? '关闭' : '取消' }}</button>
        <button v-if="!credential" class="btn gold" :disabled="saving" @click="submitReset">{{ saving ? '提交中…' : '重置密码' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.pager { display: flex; align-items: center; justify-content: space-between; margin-top: 14px; }
.row { display: flex; align-items: center; }
.gap8 { gap: 8px; }
</style>
