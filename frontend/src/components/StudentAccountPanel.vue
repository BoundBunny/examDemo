<script setup lang="ts">
import { onMounted, onBeforeUnmount, ref } from 'vue';
import { ApiError, studentAccountApi } from '../api/client';
import type { StudentAccount } from '../api/types';
import { toast, toastError } from '../composables/toast';
import Modal from './Modal.vue';

const props = defineProps<{ eventId: string; participantId: string; code: string; name: string }>();
const account = ref<StudentAccount | null>(null);
const loadError = ref(false);
const loading = ref(false);
const open = ref(false);
const busy = ref(false);
const username = ref('');
const password = ref('');
const issued = ref(false);
const pending = ref<{ key: string; username: string; password: string } | null>(null);
let disposed = false;
const loginUrl = new URL('/student/login', window.location.origin).href;

async function load() {
  loading.value = true;
  try { const result = await studentAccountApi.status(props.eventId, props.participantId); if (!disposed) { account.value = result; loadError.value = false; } }
  catch { if (!disposed) loadError.value = true; }
  finally { if (!disposed) loading.value = false; }
}
function start() {
  if (!pending.value) {
    username.value = `student-${props.code}`.slice(0, 64);
    const random = crypto.getRandomValues(new Uint8Array(18));
    password.value = Array.from(random, x => x.toString(16).padStart(2, '0')).join('');
    issued.value = false;
  }
  open.value = true;
}
async function issue() {
  if (!pending.value && (password.value.length < 12 || !/^[A-Za-z0-9_.@-]{3,64}$/.test(username.value))) {
    toast.warn('账号需 3–64 位字母、数字或 _ . @ -；密码至少 12 位'); return;
  }
  pending.value ??= { key: crypto.randomUUID(), username: username.value, password: password.value };
  busy.value = true;
  try {
    const result = await studentAccountApi.issue(props.eventId, props.participantId,
      { username: pending.value.username, password: pending.value.password }, pending.value.key);
    if (disposed) return;
    account.value = result;
    issued.value = true;
    pending.value = null;
    toast.success('学生账号已发放，请将院校编码、账号和密码交给本人');
  } catch (e) {
    toastError(e);
    if (e instanceof ApiError && e.status >= 400 && e.status < 500 && ![408, 429].includes(e.status)) pending.value = null;
  } finally { if (!disposed) busy.value = false; }
}
function close(value: boolean) {
  if (busy.value) return;
  open.value = value;
  if (!value && !pending.value) password.value = '';
}
onMounted(load);
onBeforeUnmount(() => { disposed = true; password.value = ''; pending.value = null; });
</script>

<template>
  <section class="card pad">
    <div class="sec-title" style="font-size:16px">学生登录账号</div>
    <p v-if="loading" class="muted fs13 mt12">正在查询账号…</p>
    <div v-else-if="loadError" class="mt12"><p class="fs13">账号查询失败</p><button class="btn ghost sm mt8" @click="load">重试</button></div>
    <template v-else-if="account?.exists">
      <p class="fs13 mt12">已发放：<b>{{ account.username }}</b></p>
      <p class="fs12 muted mt8">院校编码：{{ account.tenantCode }} · {{ account.status === 1 ? '启用' : '停用' }}</p>
      <a class="btn ghost sm mt12" :href="loginUrl" target="_blank" rel="noopener">学生登录入口</a>
      <p class="fs11 muted mt12">已有账号不会被重复发放或重置密码。</p>
    </template>
    <template v-else>
      <p class="fs13 muted mt12">为 {{ name }} 发放仅能查看本人二维码与状态的账号。</p>
      <button class="btn gold sm mt12" @click="start">{{ pending ? '继续查询 / 重试发放' : '发放学生账号' }}</button>
    </template>
    <Modal :model-value="open" title="发放学生账号" :subtitle="name" @update:model-value="close">
      <template v-if="issued">
        <p class="fs13">已发放，请将以下信息交给学生本人。关闭后不再显示密码。</p>
        <div class="kv mt12"><span class="k">登录地址</span><span class="fs12" style="overflow-wrap:anywhere">{{ loginUrl }}</span></div>
        <div class="kv"><span class="k">院校编码</span><b>{{ account?.tenantCode }}</b></div>
        <div class="kv"><span class="k">账号</span><b>{{ account?.username }}</b></div>
        <div class="field mt12"><label for="issued-password">初始密码</label><input id="issued-password" class="input mono" :value="password" readonly /></div>
      </template>
      <template v-else>
        <div class="field"><label for="student-username">学生账号</label><input id="student-username" v-model="username" class="input" :disabled="busy || !!pending" maxlength="64" autocomplete="off" /></div>
        <div class="field"><label for="student-password">初始密码（至少 12 位）</label><input id="student-password" v-model="password" class="input mono" :disabled="busy || !!pending" maxlength="64" autocomplete="new-password" /></div>
        <p class="fs12 muted">此账号只绑定当前活动中的本人档案，没有签到、入队、审批或资料修改权限。</p>
        <p v-if="pending && !busy" class="fs12 mt12">结果尚未确认，继续使用同一请求查询 / 重试，避免重复发号。</p>
      </template>
      <template #footer>
        <button class="btn ghost" :disabled="busy" @click="close(false)">{{ issued ? '完成' : '关闭' }}</button>
        <button v-if="!issued" class="btn gold" :disabled="busy" @click="issue">{{ busy ? '发放中…' : pending ? '查询 / 重试原请求' : '确认发放' }}</button>
      </template>
    </Modal>
  </section>
</template>
