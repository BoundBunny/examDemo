<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import Icon from '../components/Icon.vue';
import { login, roleHome } from '../stores/auth';
import { toast, toastError } from '../composables/toast';

const router = useRouter();
const route = useRoute();
const studentMode = computed(() => route.name === 'student-login');
const activeRole = ref(0);
const platformMode = computed(() => !studentMode.value && activeRole.value === 0);
const tenantCode = ref('');

const username = ref('');
const password = ref('');
const remember = ref(true);
const loading = ref(false);

const demoAccounts = [
  { label: '平台管理员', username: 'platform', password: 'platform123', role: 'PLATFORM_ADMIN', desc: '租户与租户管理员' },
  { label: '运营管理员', username: 'admin', password: 'admin123', role: 'TENANT_ADMIN', desc: '全部运营能力' },
  { label: '签到工作人员', username: 'staff1', password: 'staff123', role: 'ENTRY_STAFF', desc: '签到台 / 名录' },
  { label: '舞台工作人员', username: 'staff2', password: 'staff123', role: 'STAGE_STAFF', desc: '舞台控制 / 大屏' },
];

function fill(acc: (typeof demoAccounts)[number]) {
  username.value = acc.username;
  password.value = acc.password;
  activeRole.value = acc.role === 'PLATFORM_ADMIN' ? 0 : acc.role === 'TENANT_ADMIN' ? 1 : 2;
}

async function submit() {
  if (!username.value || !password.value) {
    toast.warn('请输入用户名和密码');
    return;
  }
  if (studentMode.value && !tenantCode.value.trim()) {
    toast.warn('请输入管理员提供的院校编码');
    return;
  }
  loading.value = true;
  try {
    const user = await login(username.value.trim(), password.value, tenantCode.value.trim(), studentMode.value);
    toast.success(`欢迎回来，${user.displayName}`);
    const redirect = route.query.redirect as string | undefined;
    const safeRedirect = redirect?.startsWith('/') && !redirect.startsWith('//') && !['/login', '/student/login'].includes(redirect);
    router.replace(user.sysRole === 'STUDENT' ? '/student' : safeRedirect ? redirect! : roleHome(user.sysRole));
    password.value = '';
  } catch (e) {
    toastError(e);
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="auth">
    <section class="auth-hero">
      <div class="ah-glow"></div>
      <svg class="ah-arch" viewBox="0 0 24 24" fill="none" stroke="#E7D9B8" stroke-width=".35">
        <path d="M3 21V9a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v12M1.5 21h21M7 7V4.5h10V7M9 11h.01M15 11h.01M9 15h.01M15 15h.01M9 19h.01M15 19h.01M12 7v2" />
      </svg>
      <div class="auth-brand">
        <div class="brand-mark">礼</div>
        <div class="brand-text"><strong>礼序</strong><span>LIXU · CEREMONY OS</span></div>
      </div>
      <div class="auth-hero-mid">
        <div class="kicker">Graduation · Check-in &amp; Stage</div>
        <h1>让每一场典礼<br />都有<em>秩序与温度</em></h1>
        <p>从扫码签到、候场排队到登台授位，礼序以一条清晰的闭环，串起毕业典礼的每个高光时刻。</p>
        <div class="auth-metrics">
          <div class="am"><b>36</b><span>院校正在使用</span></div>
          <div class="am"><b>128万+</b><span>累计签到人次</span></div>
          <div class="am"><b>99.98%</b><span>签到成功率</span></div>
        </div>
      </div>
      <div class="auth-foot">
        <span>© 2024 礼序 LIXU</span>
        <span>隐私政策</span>
        <span>服务条款</span>
      </div>
    </section>

    <section class="auth-panel">
      <div class="auth-form">
        <div class="af-head">
          <h2>{{ studentMode ? '学生登录' : '欢迎回来' }}</h2>
          <p>{{ studentMode ? '使用管理员发放的账号，查看本人的二维码与典礼状态' : '登录以进入典礼运营控制台' }}</p>
        </div>

        <div v-if="!studentMode" class="role-tabs mt20">
          <div class="role-tab" :class="{ active: activeRole === 0 }" @click="activeRole = 0">平台管理员</div>
          <div class="role-tab" :class="{ active: activeRole === 1 }" @click="activeRole = 1">运营管理员</div>
          <div class="role-tab" :class="{ active: activeRole === 2 }" @click="activeRole = 2">现场工作人员</div>
          <router-link class="role-tab" to="/student/login">学生登录</router-link>
        </div>

        <form @submit.prevent="submit">
          <div class="field" v-if="!platformMode">
            <label for="tenant-code">院校编码{{ studentMode ? ' *' : '（同名账号需填写）' }}</label>
            <input id="tenant-code" v-model="tenantCode" class="input" placeholder="请输入管理员提供的院校编码" :required="studentMode" autocomplete="organization" />
          </div>
          <div class="field">
            <label>登录账号</label>
            <div class="input-ico">
              <Icon name="user" />
              <input v-model="username" class="input" type="text" placeholder="请输入用户名" autocomplete="username" />
            </div>
          </div>
          <div class="field">
            <label>登录密码</label>
            <div class="input-ico">
              <Icon name="shield" />
              <input v-model="password" class="input" type="password" placeholder="请输入密码" autocomplete="current-password" />
            </div>
          </div>
          <div class="auth-row">
            <div class="auth-check" :class="{ on: remember }" @click="remember = !remember">
              <span class="box"><Icon name="check" /></span>记住此设备 7 天
            </div>
            <a href="#" @click.prevent>忘记密码？</a>
          </div>
          <button class="btn gold lg block" style="letter-spacing: 2px" type="submit" :disabled="loading">
            {{ loading ? '登录中…' : '登 录' }}
          </button>
        </form>

        <router-link v-if="studentMode" to="/login" class="btn ghost block mt16">管理员 / 工作人员登录</router-link>
        <div v-if="!studentMode" class="auth-sep">或使用演示账号快速登录</div>
        <div v-if="!studentMode" class="demo-grid">
          <button v-for="a in demoAccounts" :key="a.username" class="demo-card" type="button" @click="fill(a)">
            <b>{{ a.label }}</b>
            <span>{{ a.username }} / {{ a.password }}</span>
            <em>{{ a.desc }}</em>
          </button>
        </div>

        <div class="auth-note">
          首次登录？请联系所在院校的租户管理员开通账号。<br />登录即表示同意《数据安全与隐私保护说明》。
        </div>
      </div>
    </section>
  </div>
</template>

<style scoped>
.role-tabs {
  grid-template-columns: repeat(4, 1fr) !important;
}
@media (max-width: 520px) {
  .role-tabs {
    grid-template-columns: repeat(2, 1fr) !important;
  }
}
.demo-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.demo-card {
  display: flex;
  flex-direction: column;
  gap: 2px;
  text-align: left;
  padding: 10px 12px;
  border: 1px solid var(--line);
  background: rgba(255, 255, 255, 0.55);
  border-radius: 10px;
  cursor: pointer;
  transition: all 0.16s ease;
}
.demo-card:hover {
  border-color: var(--gold-2);
  background: var(--gold-wash);
}
.demo-card b {
  font-size: 12.5px;
  color: var(--ink);
}
.demo-card span {
  font-size: 11.5px;
  color: var(--muted);
  font-family: var(--sans);
  letter-spacing: 0.2px;
}
.demo-card em {
  font-size: 11px;
  color: var(--gold-ink);
  font-style: normal;
  opacity: 0.85;
}
@media (max-width: 520px) {
  .demo-grid {
    grid-template-columns: 1fr;
  }
}
</style>
