<script setup lang="ts">
import { computed, ref } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import Icon from '../components/Icon.vue';
import ScrubStage from '../components/ScrubStage.vue';
import { login, roleHome } from '../stores/auth';
import { toast, toastError } from '../composables/toast';
import brandLogo from '../assets/brand/sp-mark-sider.png';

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

// 发布会滚动故事区（登录页下方）。可用 ?noscrub=1 关闭。
const showScrub = !new URLSearchParams(location.search).has('noscrub');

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

/** 切换登录身份：平台管理员不属于任何租户，切到该 Tab 时清空残留的院校编码 */
function selectRole(role: number) {
  activeRole.value = role;
  if (role === 0) tenantCode.value = '';
}

/** 顶部营销导航：游客无对应页面，给出登录引导而非静默无响应 */
function guestHint(label: string) {
  toast.info(`${label}属于登录后的现场功能，请先登录控制台查看`);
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
    // 平台管理员不属于任何租户（tenant_id 为 NULL），不能带院校编码，否则后端按 t.code 过滤会查不到账号。
    const effectiveTenantCode = platformMode.value ? '' : tenantCode.value.trim();
    const user = await login(username.value.trim(), password.value, effectiveTenantCode, studentMode.value);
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
  <div class="kn kn-login">
    <nav class="kn-nav">
      <div class="kn-brand"><img class="kn-logo" :src="brandLogo" alt="SP" /><span class="kn-brand-name">SIGNATURE<b>PLATFORM</b></span></div>
      <div class="kn-links">
        <a @click.prevent="guestHint('典礼流程')">典礼流程</a>
        <a @click.prevent="guestHint('现场大屏')">现场大屏</a>
        <a @click.prevent="guestHint('数据洞察')">数据洞察</a>
        <router-link class="cta" :to="studentMode ? '/login' : '/student/login'">{{ studentMode ? '管理员登录' : '学生登录' }} ›</router-link>
      </div>
    </nav>

    <div class="kn-inner">
      <!-- 左侧品牌陈述 -->
      <section class="kn-hero">
        <div class="kn-label kn-kicker">Graduation · Check-in &amp; Stage</div>
        <h1>让每一场典礼<br />都有<em>秩序与温度</em>。</h1>
        <p>从扫码签到、候场排队到登台授位，礼序以一条清晰的闭环，串起毕业典礼的每个高光时刻。</p>
        <div class="kn-metrics">
          <div class="m"><b>36</b><span>院校正在使用</span></div>
          <div class="m"><b>128万+</b><span>累计签到人次</span></div>
          <div class="m"><b>99.98%</b><span>签到成功率</span></div>
        </div>
      </section>

      <!-- 右侧登录面板 -->
      <section class="kn-panel">
        <h2>{{ studentMode ? '学生登录' : '欢迎回来' }}</h2>
        <p class="kn-sub">{{ studentMode ? '使用管理员发放的账号，查看本人的二维码与典礼状态' : '登录以进入典礼运营控制台' }}</p>

        <div v-if="!studentMode" class="kn-tabs">
          <div class="kn-tab" :class="{ active: activeRole === 0 }" @click="selectRole(0)">平台管理员</div>
          <div class="kn-tab" :class="{ active: activeRole === 1 }" @click="selectRole(1)">运营管理员</div>
          <div class="kn-tab" :class="{ active: activeRole === 2 }" @click="selectRole(2)">现场工作人员</div>
          <router-link class="kn-tab" to="/student/login">学生登录</router-link>
        </div>

        <form @submit.prevent="submit">
          <div class="kn-field" v-if="!platformMode">
            <label for="tenant-code">院校编码{{ studentMode ? ' *' : '（同名账号需填写）' }}</label>
            <input id="tenant-code" v-model="tenantCode" class="kn-input" placeholder="请输入管理员提供的院校编码" :required="studentMode" autocomplete="organization" />
          </div>
          <div class="kn-field">
            <label>登录账号</label>
            <div class="kn-input-wrap">
              <Icon class="ico" name="user" />
              <input v-model="username" class="kn-input" type="text" placeholder="请输入用户名" autocomplete="username" />
            </div>
          </div>
          <div class="kn-field">
            <label>登录密码</label>
            <div class="kn-input-wrap">
              <Icon class="ico" name="shield" />
              <input v-model="password" class="kn-input" type="password" placeholder="请输入密码" autocomplete="current-password" />
            </div>
          </div>
          <button class="kn-btn block lg" type="submit" :disabled="loading" style="margin-top: 6px">
            {{ loading ? '登录中…' : '登录' }}
          </button>
        </form>

        <template v-if="!studentMode">
          <div class="kn-demo" style="margin-top: 18px">
            <button v-for="a in demoAccounts" :key="a.username" type="button" @click="fill(a)">
              <b>{{ a.label }}</b>
              <span>{{ a.username }} / {{ a.password }}</span>
            </button>
          </div>
        </template>
        <router-link v-else to="/login" class="kn-btn ghost block" style="margin-top: 18px">管理员 / 工作人员登录</router-link>

        <div class="kn-note">
          首次登录？请联系所在院校的租户管理员开通账号。<br />
          登录即表示同意《数据安全与隐私保护说明》。
        </div>
      </section>
    </div>

    <!-- 滚动擦洗帧序列：向下滚动体验“扫描建档 → 授位定格” -->
    <div v-if="showScrub">
      <ScrubStage
        :length="3.4"
        kicker="SCAN · STAGE · MOMENT"
        title="扫描、入场，"
        shadow="直到名字被念出。"
        subtitle="每一次扫码点亮一格，每一格都通往舞台。礼序用一条清晰的闭环，把签到与授位之间的每一步，稳稳接住。"
      />
    </div>

    <footer class="kn-login-foot">
      <span>© 2024 SIGNATURE PLATFORM · CEREMONY OS</span>
      <span>隐私政策 · 服务条款</span>
    </footer>
  </div>
</template>

<style scoped>
.kn-login-foot {
  position: relative;
  display: flex; align-items: center; justify-content: space-between;
  padding: 28px 56px; border-top: 1px solid rgba(255, 255, 255, 0.10);
  font-size: 13px; color: #86868b;
}
@media (max-width: 860px) { .kn-login-foot { padding: 22px 20px; font-size: 12px; } }
</style>
