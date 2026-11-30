<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import Modal from '../components/Modal.vue';
import StatusPill from '../components/StatusPill.vue';
import { platformApi } from '../api/client';
import type { PlatformAccount, PlatformAccountResult } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { fmtDateTime } from '../utils/format';

const accounts = ref<PlatformAccount[]>([]);
const loading = ref(true);

async function load() {
  loading.value = true;
  try { accounts.value = await platformApi.accounts(); }
  catch (e) { toastError(e); }
  finally { loading.value = false; }
}

const showCreate = ref(false);
const creating = ref(false);
const created = ref<PlatformAccountResult | null>(null);
const form = reactive({ username: '', displayName: '', password: '' });

function openCreate() {
  form.username = ''; form.displayName = ''; form.password = '';
  created.value = null;
  showCreate.value = true;
}

async function submit() {
  creating.value = true;
  try {
    created.value = await platformApi.createAccount({ ...form });
    toast.success('平台管理员已创建');
    await load();
  } catch (e) { toastError(e); }
  finally { creating.value = false; }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="平台 / 平台账号" active-key="platform-accounts">
    <main class="page">
      <div class="pg-head">
        <div>
          <div class="eyebrow">Platform · Accounts</div>
          <h2>平台账号</h2>
          <p>管理平台自身的运营管理员账号。平台账号可跨租户管理院校、查看运营看板与平台审计，不介入单场活动业务。</p>
        </div>
        <div class="head-actions">
          <button class="btn ghost" @click="load"><Icon name="refresh" />刷新</button>
          <button class="btn gold" @click="openCreate"><Icon name="plus" />新建平台管理员</button>
        </div>
      </div>

      <div class="card pad">
        <div class="sec-head" style="margin-bottom: 12px">
          <div><div class="sec-title">平台管理员</div><div class="sec-sub">共 {{ accounts.length }} 个账号</div></div>
        </div>
        <div class="table-wrap">
          <table class="tbl">
            <thead>
              <tr><th>账号</th><th>登录名</th><th>最近登录</th><th>创建时间</th><th>状态</th></tr>
            </thead>
            <tbody>
              <tr v-for="a in accounts" :key="a.id">
                <td>
                  <div class="tname">
                    <span class="tlogo">{{ (a.displayName || a.username).slice(0, 1) }}</span>
                    <div><div class="nm">{{ a.displayName }}</div><div class="sub">{{ a.username }}</div></div>
                  </div>
                </td>
                <td class="fs13 muted">{{ a.username }}</td>
                <td class="fs13 muted">{{ fmtDateTime(a.lastLoginAt) }}</td>
                <td class="fs13 muted">{{ fmtDateTime(a.createdAt) }}</td>
                <td><StatusPill :status="a.status === 1 ? 'ENABLED' : 'DISABLED'" /></td>
              </tr>
              <tr v-if="!loading && !accounts.length">
                <td colspan="5" class="muted" style="text-align: center; padding: 28px">暂无平台账号</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </main>

    <Modal v-model="showCreate" title="新建平台管理员" subtitle="可跨租户管理院校；密码可留空自动生成">
      <div class="grid g2">
        <div class="field"><label>姓名</label><input v-model="form.displayName" class="input" placeholder="如 李运营" /></div>
        <div class="field"><label>登录名 *</label><input v-model="form.username" class="input" placeholder="3-64 位字母数字 _ . @ -" /></div>
      </div>
      <div class="field"><label>初始密码</label><input v-model="form.password" class="input" type="password" placeholder="留空自动生成（至少 8 位）" /></div>

      <div v-if="created" class="result-banner success" style="margin-top: 12px">
        <div>
          <b>平台管理员账号已创建</b>
          <div class="fs13" style="margin-top: 6px">登录名：<b>{{ created.username }}</b> · 初始密码：<b>{{ created.password }}</b></div>
          <div class="fs12 muted" style="margin-top: 4px">请妥善保存，首次登录后建议尽快修改密码。</div>
        </div>
      </div>
      <template #footer>
        <button class="btn ghost" @click="showCreate = false">{{ created ? '关闭' : '取消' }}</button>
        <button v-if="!created" class="btn gold" :disabled="creating" @click="submit">{{ creating ? '创建中…' : '创建账号' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>
