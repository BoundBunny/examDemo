<script setup lang="ts">
import { computed, onMounted, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import { eventApi, memberApi } from '../api/client';
import type { EventSummary, Member } from '../api/types';
import { toastError } from '../composables/toast';
import { eventState, findEvent, syncEventList } from '../stores/events';
import { authState } from '../stores/auth';
import { avatarClass, fmtDate, initials } from '../utils/format';

const route = useRoute();
const eventId = useEventId();

const ev = ref<EventSummary | null>(findEvent(eventId.value) || null);
const members = ref<Member[]>([]);
const loading = ref(false);
const displayLink = ref('');
async function pairDisplay() {
  try {
    const result = await eventApi.displayToken(eventId.value);
    displayLink.value = `${location.origin}${result.displayPath}`;
  } catch (error) { toastError(error); }
}

const roleLabel: Record<string, string> = {
  TENANT_ADMIN: '运营管理员',
  ENTRY_STAFF: '签到工作人员',
  STAGE_STAFF: '舞台工作人员',
  DISPLAY: '大屏设备',
};
const roleCls: Record<string, string> = {
  TENANT_ADMIN: 'navy',
  ENTRY_STAFF: 'blue',
  STAGE_STAFF: 'blue',
  DISPLAY: 'gray',
};

const checkItems = computed(() => [
  { title: '参与者名册', desc: `已建档 ${ev.value?.stats?.total ?? 0} 人`, ok: (ev.value?.stats?.total ?? 0) > 0 },
  { title: '二维码准备', desc: '请核对签发状态并实测打印件', ok: false },
  { title: '签到点设备', desc: '请用现场设备完成一次扫码验收', ok: false },
  { title: '现场大屏', desc: '请在大屏页面核对同步时间与连接提示', ok: false },
  { title: '工作人员授权', desc: `已授权 ${members.value.filter(m => m.enabled).length} 条活动角色`, ok: members.value.some(m => m.enabled) },
]);

const evProgress = computed(() => {
  const t = ev.value?.stats?.total ?? 0;
  const c = ev.value?.stats?.checkedIn ?? 0;
  return t ? Math.round((c / t) * 1000) / 10 : 0;
});

async function load() {
  syncEventList(authState.events);
  loading.value = true;
  try {
    const detail = await eventApi.get(eventId.value);
    ev.value = detail;
  } catch (e) {
    toastError(e);
  }
  try {
    members.value = await memberApi.list(eventId.value);
  } catch {
    members.value = [];
  } finally {
    loading.value = false;
  }
}

onMounted(load);
</script>

<template>
  <AppShell crumb="工作台 / 活动管理 / 活动详情" active-key="events">
    <main class="page event-detail-page">
      <div class="row mb16" style="gap: 8px">
        <router-link class="btn sm ghost" to="/events"><Icon name="right" style="transform: rotate(180deg)" />返回活动列表</router-link>
      </div>

      <!-- event hero -->
      <section class="card" style="border: 0; overflow: hidden; position: relative; background: linear-gradient(120deg, var(--dark-stage), var(--dark-stage) 55%, var(--dark-bar)); color: var(--dark-text); margin-bottom: 18px">
        <div style="position: absolute; inset: 0; background: radial-gradient(560px 300px at 90% -20%, rgba(201, 164, 99, 0.28), transparent 60%)"></div>
        <div style="position: relative; display: flex; align-items: flex-start; justify-content: space-between; gap: 24px; padding: 26px 30px; flex-wrap: wrap">
          <div>
            <div class="row" style="gap: 10px">
              <StatusPill :status="ev?.status" />
              <span style="font-size: 12px; letter-spacing: 1.5px; color: var(--dark-muted)">{{ ev?.code }}</span>
            </div>
            <h2 class="serif" style="font-size: 28px; letter-spacing: 1.5px; margin-top: 12px; color: var(--dark-text)">{{ ev?.name || '活动详情' }}</h2>
            <div class="row" style="gap: 22px; margin-top: 12px; font-size: 12.5px; color: var(--dark-muted); flex-wrap: wrap">
              <span style="display: inline-flex; gap: 6px; align-items: center"><Icon name="calendar" />{{ fmtDate(ev?.startsAt) }} · {{ fmtDate(ev?.endsAt) }}</span>
              <span style="display: inline-flex; gap: 6px; align-items: center"><Icon name="location" />{{ ev?.venue }}</span>
              <span style="display: inline-flex; gap: 6px; align-items: center"><Icon name="users" />{{ ev?.stats?.total ?? 0 }} 位参与者</span>
            </div>
          </div>
          <div class="row" style="gap: 10px; flex: 0 0 auto">
            <button class="btn ghost sm" style="background: rgba(255, 255, 255, 0.06); border-color: rgba(255, 255, 255, 0.16); color: var(--line)"><Icon name="edit" />编辑</button>
            <router-link class="btn gold sm" :to="`/events/${eventId}/checkin`"><Icon name="checkCircle" />前往签到台</router-link>
          </div>
        </div>
      </section>

      <!-- mini stats -->
      <div class="grid g4 mb20">
        <div class="card pad" style="padding: 16px 18px">
          <div class="fs12 muted">参与者总数</div>
          <div class="serif" style="font-size: 26px; margin-top: 4px">{{ ev?.stats?.total ?? 0 }}</div>
          <div class="fs12" style="color: var(--green); margin-top: 2px">已建码 {{ ev?.stats?.total ?? 0 }}</div>
        </div>
        <div class="card pad" style="padding: 16px 18px">
          <div class="fs12 muted">已签到</div>
          <div class="serif" style="font-size: 26px; margin-top: 4px">{{ ev?.stats?.checkedIn ?? 0 }}</div>
          <div class="fs12 muted" style="margin-top: 2px">签到率 {{ evProgress }}%</div>
        </div>
        <div class="card pad" style="padding: 16px 18px">
          <div class="fs12 muted">现场工作人员</div>
          <div class="serif" style="font-size: 26px; margin-top: 4px">{{ members.length }}</div>
          <div class="fs12 muted" style="margin-top: 2px">活动级授权成员</div>
        </div>
        <div class="card pad" style="padding: 16px 18px">
          <div class="fs12 muted">角色覆盖</div>
          <div class="serif" style="font-size: 26px; margin-top: 4px">{{ new Set(members.map((m) => m.roleCode)).size }}</div>
          <div class="fs12 muted" style="margin-top: 2px">已分配角色类别</div>
        </div>
      </div>

      <div class="grid" style="grid-template-columns: 1.7fr 1fr">
        <!-- left -->
        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head">
              <div><div class="sec-title">开场检查</div><div class="sec-sub">典礼开始前的关键就绪项</div></div>
              <span class="pill amber"><span class="dot"></span>{{ checkItems.filter((c) => c.ok).length }} / {{ checkItems.length }} 就绪</span>
            </div>
            <div v-for="c in checkItems" :key="c.title" class="check-row">
              <span class="check-ico" :class="c.ok ? 'ok' : 'warn'"><Icon :name="c.ok ? 'check' : 'warn'" /></span>
              <div class="grow"><div class="fw6 fs13">{{ c.title }}</div><div class="fs12 muted">{{ c.desc }}</div></div>
              <span class="pill" :class="c.ok ? 'green' : 'amber'">{{ c.ok ? '通过' : '待处理' }}</span>
            </div>
          </div>

          <div class="card pad">
            <div class="sec-head">
              <div><div class="sec-title">成员与授权</div><div class="sec-sub">活动级角色与权限范围</div></div>
              <router-link class="btn ghost sm" :to="`/events/${eventId}/members`"><Icon name="plus" />授权成员</router-link>
            </div>
            <div class="table-wrap">
              <table class="tbl tight">
                <thead><tr><th>成员</th><th>角色</th><th>授权范围</th><th>状态</th></tr></thead>
                <tbody>
                  <tr v-for="m in members" :key="m.userId + m.roleCode">
                    <td>
                      <div class="name-cell">
                        <span class="avatar" :class="avatarClass(m.displayName)">{{ initials(m.displayName) }}</span>
                        <div><div class="nm">{{ m.displayName }}</div><div class="sub">{{ m.username }}</div></div>
                      </div>
                    </td>
                    <td><span class="pill" :class="roleCls[m.roleCode] || 'gray'">{{ m.roleCode }}</span></td>
                    <td class="fs12">{{ roleLabel[m.roleCode] || m.roleCode }}</td>
                    <td><span class="pill" :class="m.enabled ? 'green' : 'gray'"><span class="dot"></span>{{ m.enabled ? '启用' : '停用' }}</span></td>
                  </tr>
                  <tr v-if="!members.length"><td colspan="4" class="tc muted" style="padding: 24px">暂无成员数据</td></tr>
                </tbody>
              </table>
            </div>
          </div>
        </div>

        <!-- right -->
        <div class="col" style="gap: 18px">
          <div class="card pad">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">活动信息</div></div>
            <div class="kv"><span class="k">活动编号</span><span class="v mono">{{ ev?.code || '—' }}</span></div>
            <div class="kv"><span class="k">所属租户</span><span class="v">{{ authState.user?.tenantName || '—' }}</span></div>
            <div class="kv"><span class="k">典礼类型</span><span class="v">毕业典礼 · 授位</span></div>
            <div class="kv"><span class="k">开始时间</span><span class="v">{{ fmtDate(ev?.startsAt) }}</span></div>
            <div class="kv"><span class="k">结束时间</span><span class="v">{{ fmtDate(ev?.endsAt) }}</span></div>
            <div class="kv"><span class="k">场地</span><span class="v">{{ ev?.venue || '—' }}</span></div>
            <div class="kv"><span class="k">我的角色</span><span class="v">{{ roleLabel[ev?.roleCode || ''] || ev?.roleCode || '—' }}</span></div>
          </div>

          <div class="card pad">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">快捷入口</div></div>
            <div class="col" style="gap: 10px">
              <router-link class="btn ghost block" :to="`/events/${eventId}/participants`"><Icon name="users" />参与者名录</router-link>
              <router-link class="btn ghost block" :to="`/events/${eventId}/qr-print`"><Icon name="qr" />二维码与补发</router-link>
              <router-link class="btn ghost block" :to="`/events/${eventId}/audit`"><Icon name="history" />审计日志</router-link>
              <button v-if="authState.user?.sysRole === 'TENANT_ADMIN'" class="btn ghost block" @click="pairDisplay">生成只读大屏链接（12 小时）</button>
              <div v-if="displayLink" style="overflow-wrap: anywhere; font-size: 12px">
                请将此受控链接交给大屏设备：<a :href="displayLink" target="_blank" rel="noopener noreferrer">打开只读大屏</a>
                <input aria-label="只读大屏链接" readonly :value="displayLink" style="width: 100%" @focus="($event.target as HTMLInputElement).select()" />
              </div>
            </div>
          </div>

          <div class="card pad">
            <div class="sec-head"><div class="sec-title" style="font-size: 16px">关键节点</div></div>
            <div class="tl">
              <div class="tl-item green"><div class="tl-time">08:30</div><div class="tl-title">签到点开放</div><div class="tl-desc">ENTRY-01 / ENTRY-02 就绪</div></div>
              <div class="tl-item green"><div class="tl-time">10:30</div><div class="tl-title">授位仪式开始</div><div class="tl-desc">主舞台 · 第 1 轮</div></div>
              <div class="tl-item blue"><div class="tl-time">12:00</div><div class="tl-title">中场休息</div><div class="tl-desc">候场队列暂停叫号</div></div>
              <div class="tl-item"><div class="tl-time">17:00</div><div class="tl-title">典礼结束</div><div class="tl-desc">生成统计报告</div></div>
            </div>
          </div>
        </div>
      </div>
    </main>
  </AppShell>
</template>

<style scoped>
.page.event-detail-page {
  padding-top: 96px;
}
@media (max-width: 600px) {
  .page.event-detail-page { padding-top: 88px; }
}
.check-row {
  display: flex;
  align-items: center;
  gap: 13px;
  padding: 13px 0;
  border-bottom: 1px dashed var(--line-2);
}
.check-row:last-child {
  border-bottom: 0;
}
.check-ico {
  width: 30px;
  height: 30px;
  border-radius: 9px;
  display: grid;
  place-items: center;
  flex: 0 0 30px;
}
.check-ico.ok {
  background: var(--green-soft);
  color: #3c6a4b;
}
.check-ico.warn {
  background: var(--amber-soft);
  color: var(--gold-ink);
}
.check-ico :deep(.ic) {
  width: 16px;
  height: 16px;
}
</style>
