<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute } from 'vue-router';
import AppShell from '../components/AppShell.vue';
import Icon from '../components/Icon.vue';
import StatusPill from '../components/StatusPill.vue';
import Modal from '../components/Modal.vue';
import QrImage from '../components/QrImage.vue';
import StudentAccountPanel from '../components/StudentAccountPanel.vue';
import { authState } from '../stores/auth';
import { participantApi, type ParticipantInput } from '../api/client';
import type { Participant } from '../api/types';
import { toast, toastError } from '../composables/toast';
import { avatarClass, fmtDateTime, fmtTime, initials } from '../utils/format';

const route = useRoute();
const eventId = useEventId();
const participantId = computed(() => route.params.participantId as string);

const p = ref<Participant | null>(null);
const loading = ref(false);
const qrKey = ref(0);

const stageLabel: Record<string, string> = {
  NOT_QUEUED: '未入队',
  WAITING: '候场中',
  ON_STAGE: '正在上台',
  DONE: '已完成授位',
  SKIPPED: '已跳过',
};

const flow = computed(() => {
  const d = p.value;
  const checkedIn = !!d?.checkedIn;
  const queued = d && ['WAITING', 'ON_STAGE', 'DONE', 'SKIPPED'].includes(d.stageStatus);
  const onStage = d?.stageStatus === 'ON_STAGE';
  const done = d?.stageStatus === 'DONE';
  return [
    { key: 'created', title: '已建档', desc: d ? `${fmtDateTime(d.createdAt)} · 参与者建档` : '', state: 'done' },
    { key: 'checked', title: '已签到', desc: checkedIn && d ? `${fmtDateTime(d.checkedInAt)} · ${d.checkedInByName || '签到场'}` : '待签到', state: checkedIn ? 'done' : 'todo' },
    { key: 'queued', title: '加入候场队列', desc: queued ? '已加入候场队列' : '待入队', state: queued ? 'done' : 'todo' },
    { key: 'onstage', title: '正在上台', desc: onStage ? `第 ${d?.stageRound} 轮` : done ? '已完成' : '待上台', state: onStage ? 'cur' : done ? 'done' : 'todo' },
    { key: 'done', title: '完成授位', desc: done ? '已完成授位' : '待完成', state: done ? 'done' : 'todo' },
  ];
});

let loadGeneration = 0;
async function load() {
  const generation = ++loadGeneration;
  loading.value = true;
  try {
    const participant = await participantApi.get(eventId.value, participantId.value);
    if (generation === loadGeneration) p.value = participant;
  } catch (e) {
    if (generation === loadGeneration) toastError(e);
  } finally {
    if (generation === loadGeneration) loading.value = false;
  }
}

const canEdit = computed(() => authState.user?.sysRole === 'TENANT_ADMIN');
const editorOpen = ref(false);
const saving = ref(false);
const form = reactive<ParticipantInput>({});

function openEditor() {
  if (!p.value || !canEdit.value) return;
  const { name, code, email, college, seatNo, program, note } = p.value;
  Object.assign(form, { name, code, email, college, seatNo, program, note });
  editorOpen.value = true;
}

async function saveProfile() {
  if (saving.value || !p.value || !canEdit.value) return;
  if (!form.name?.trim()) {
    toast.warn('请填写姓名');
    return;
  }
  const event = eventId.value;
  const participant = participantId.value;
  saving.value = true;
  try {
    const updated = await participantApi.update(event, participant, { ...form, name: form.name.trim() });
    if (eventId.value === event && participantId.value === participant) {
      p.value = updated;
      editorOpen.value = false;
      toast.success('已更新参与者资料');
    }
  } catch (e) {
    toastError(e);
  } finally {
    saving.value = false;
  }
}

/* reissue */
const confirmOpen = ref(false);
const busy = ref(false);
async function doReissue() {
  if (!canEdit.value) return;
  busy.value = true;
  try {
    const res = await participantApi.reissueQr(eventId.value, participantId.value);
    toast.success(`已补发新码（版本 v${res.tokenVersion}）`);
    qrKey.value++;
    confirmOpen.value = false;
  } catch (e) {
    toastError(e);
  } finally {
    busy.value = false;
  }
}

watch([eventId, participantId], () => {
  editorOpen.value = false;
  confirmOpen.value = false;
  p.value = null;
  void load();
}, { immediate: true });
</script>

<template>
  <AppShell crumb="工作台 / 参与者名录 / 档案" active-key="participants">
    <main class="page">
      <div class="pg-head">
        <div><div class="eyebrow">Participants · 参与者名录</div><h2>参与者档案</h2><p>ID {{ p?.id || '—' }}</p></div>
        <div class="head-actions"><router-link class="btn ghost" :to="`/events/${eventId}/participants`"><Icon name="right" style="transform: rotate(180deg)" />返回名录</router-link></div>
      </div>

      <div v-if="loading" class="card pad tc muted" style="padding: 40px">加载中…</div>

      <template v-else-if="p">
        <div class="pd-hero mb20">
          <span class="avatar" :class="avatarClass(p.name)">{{ initials(p.name) }}</span>
          <div style="flex: 1">
            <h2>{{ p.name }}</h2>
            <div class="pd-sub">
              <span><Icon name="qr" />编号 {{ p.code }}</span>
              <span><Icon name="mail" />{{ p.email }}</span>
              <span><Icon name="building" />{{ p.college }}</span>
            </div>
            <div class="pd-tags">
              <span class="pill">座位 {{ p.seatNo }}</span>
              <span class="pill">第 {{ p.stageRound || 1 }} 轮</span>
              <span class="pill">{{ p.program || '—' }}</span>
            </div>
          </div>
          <div v-if="canEdit" class="row" style="gap: 8px; align-self: flex-start">
            <button type="button" class="btn ghost" style="background: rgba(255, 255, 255, 0.08); border-color: rgba(255, 255, 255, 0.16); color: var(--accent-soft)" @click="openEditor"><Icon name="edit" />编辑资料</button>
          </div>
        </div>

        <div class="grid" style="grid-template-columns: 1.6fr 1fr">
          <div class="col" style="gap: 18px">
            <StudentAccountPanel v-if="authState.user?.sysRole === 'TENANT_ADMIN'" :key="`${eventId}:${p.id}`" :event-id="eventId" :participant-id="p.id" :code="p.code" :name="p.name" />
            <div class="grid g2" style="gap: 16px">
              <div class="stat-tile">
                <div class="l">签到状态</div>
                <div class="row" style="justify-content: space-between; align-items: center">
                  <div class="v" :style="{ color: p.checkedIn ? 'var(--green)' : 'var(--muted)' }">{{ p.checkedIn ? '已签到' : '未签到' }}</div>
                  <span class="pill" :class="p.checkedIn ? 'green' : 'gray'"><span class="dot"></span>{{ p.checkedIn ? '有效' : '待签到' }}</span>
                </div>
                <div class="kv mt12" style="border-top: 1px dashed var(--line-2)"><span class="k">签到时间</span><span class="v">{{ p.checkedInAt ? fmtTime(p.checkedInAt) : '—' }}</span></div>
                <div class="kv"><span class="k">操作人员</span><span class="v">{{ p.checkedInByName || '—' }}</span></div>
                <div class="kv"><span class="k">签到轮次</span><span class="v">第 {{ p.checkinRound || 1 }} 轮</span></div>
              </div>
              <div class="stat-tile">
                <div class="l">上台状态</div>
                <div class="row" style="justify-content: space-between; align-items: center">
                  <div class="v" style="color: var(--navy)">{{ stageLabel[p.stageStatus] || p.stageStatus }}</div>
                  <StatusPill :status="p.stageStatus" />
                </div>
                <div class="kv mt12" style="border-top: 1px dashed var(--line-2)"><span class="k">舞台轮次</span><span class="v">第 {{ p.stageRound || 1 }} 轮</span></div>
                <div class="kv"><span class="k">当前阶段</span><span class="v">{{ stageLabel[p.stageStatus] || p.stageStatus }}</span></div>
                <div class="kv"><span class="k">备注</span><span class="v">{{ p.note || '—' }}</span></div>
              </div>
            </div>

            <div class="card pad">
              <div class="sec-head"><div class="sec-title" style="font-size: 16px">专属二维码</div><span class="pill gold">唯一</span></div>
              <div class="qrcode-big">
                <QrImage :key="qrKey" :event-id="eventId" :participant-id="p.id" :size="184" />
              </div>
              <div class="tc mt12">
                <div class="mono fw6" style="letter-spacing: 1px; font-size: 14px">{{ p.code }}</div>
                <div class="fs12 muted mt4">签到与舞台共用同一二维码</div>
              </div>
              <div v-if="canEdit" class="row mt16" style="gap: 8px">
                <router-link class="btn sm ghost grow" :to="`/events/${eventId}/qr-print`"><Icon name="printer" />打印</router-link>
                <button class="btn sm gold grow" @click="confirmOpen = true"><Icon name="refresh" />补发新码</button>
              </div>
              <div v-if="canEdit" class="fs11 muted mt12" style="line-height: 1.7; text-align: center">补发后原码自动失效；重印只读不换码。</div>
            </div>
          </div>

          <div class="col" style="gap: 18px">
            <div class="card pad">
              <div class="sec-head"><div><div class="sec-title">状态流转</div><div class="sec-sub">从建档到完成授位的完整链路</div></div></div>
              <div class="flowline">
                <div v-for="f in flow" :key="f.key" class="fl-row">
                  <span class="fl-dot" :class="f.state === 'done' ? 'done' : f.state === 'cur' ? 'cur' : ''">
                    <Icon v-if="f.state === 'done'" name="check" /><Icon v-else-if="f.state === 'cur'" name="mic" />
                  </span>
                  <div class="fl-body"><b>{{ f.title }}</b><p>{{ f.desc }}</p></div>
                </div>
              </div>
            </div>
          </div>
        </div>
      </template>

      <div v-else class="card pad tc muted" style="padding: 40px">未找到该参与者</div>
    </main>

    <Modal v-model="editorOpen" title="编辑参与者" :subtitle="p?.name">
      <form id="participant-profile-form" @submit.prevent="saveProfile">
        <div class="form-grid">
          <div class="field"><label for="profile-name">姓名 *</label><input id="profile-name" v-model="form.name" class="input" required placeholder="请输入姓名" /></div>
          <div class="field"><label for="profile-code">编号</label><input id="profile-code" v-model="form.code" class="input" placeholder="如 G2024-0001" /></div>
          <div class="field"><label for="profile-email">邮箱</label><input id="profile-email" v-model="form.email" class="input" type="email" placeholder="name@lixu.edu.cn" /></div>
          <div class="field"><label for="profile-college">学院</label><input id="profile-college" v-model="form.college" class="input" placeholder="请输入学院" /></div>
          <div class="field"><label for="profile-seat">座位号</label><input id="profile-seat" v-model="form.seatNo" class="input" placeholder="如 A-01-14" /></div>
          <div class="field"><label for="profile-program">学位 / 项目</label><input id="profile-program" v-model="form.program" class="input" placeholder="如 硕士" /></div>
        </div>
        <div class="field"><label for="profile-note">备注</label><textarea id="profile-note" v-model="form.note" class="input" rows="2" placeholder="可选备注"></textarea></div>
      </form>
      <template #footer>
        <button type="button" class="btn ghost" :disabled="saving" @click="editorOpen = false">取消</button>
        <button type="submit" form="participant-profile-form" class="btn primary" :disabled="saving">{{ saving ? '保存中…' : '保存' }}</button>
      </template>
    </Modal>

    <Modal v-model="confirmOpen" title="补发新二维码" subtitle="原码将立即失效">
      <p class="fs14">确定为 <b>{{ p?.name }}</b> 补发新的二维码吗？补发后原二维码立即失效，参与者需使用新码完成后续签到 / 入队。</p>
      <template #footer>
        <button class="btn ghost" @click="confirmOpen = false">取消</button>
        <button class="btn gold" :disabled="busy" @click="doReissue">{{ busy ? '处理中…' : '确认补发' }}</button>
      </template>
    </Modal>
  </AppShell>
</template>

<style scoped>
.pd-hero {
  background: linear-gradient(160deg, var(--dark-stage), var(--dark-bar));
  color: var(--dark-text);
  border-radius: 18px;
  padding: 26px 28px;
  display: flex;
  align-items: center;
  gap: 22px;
  position: relative;
  overflow: hidden;
}
.pd-hero::after {
  content: '';
  pointer-events: none;
  position: absolute;
  right: -40px;
  bottom: -60px;
  width: 200px;
  height: 200px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(170, 186, 241, 0.16), transparent 70%);
}
.pd-hero :deep(.avatar) {
  --av: 76px;
  border: 2px solid rgba(170, 186, 241, 0.4);
}
.pd-hero h2 {
  font-family: var(--serif);
  font-size: 30px;
  letter-spacing: 2px;
  color: var(--dark-text);
  margin: 0;
}
.pd-hero .pd-sub {
  margin-top: 7px;
  font-size: 12.5px;
  color: var(--dark-muted);
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
}
.pd-hero .pd-sub :deep(.ic) {
  width: 13px;
  height: 13px;
  vertical-align: -2px;
  margin-right: 4px;
}
.pd-hero .pd-tags {
  margin-top: 12px;
  display: flex;
  gap: 8px;
}
.pd-hero .pd-tags .pill {
  background: rgba(255, 255, 255, 0.09);
  color: #cbd8e4;
}
.qrcode-big {
  width: 200px;
  height: 200px;
  margin: 0 auto;
  border-radius: 12px;
  background: #fff;
  padding: 8px;
  border: 1px solid var(--line);
}
.stat-tile {
  background: var(--page-bg);
  border: 1px solid var(--line-2);
  border-radius: 14px;
  padding: 16px;
}
.stat-tile .l {
  font-size: 12px;
  color: var(--muted);
}
.stat-tile .row > .v {
  font-family: var(--serif);
  font-size: 26px;
  margin-top: 0;
}
.flowline {
  display: flex;
  flex-direction: column;
  gap: 0;
}
.fl-row {
  display: flex;
  gap: 14px;
  position: relative;
  padding-bottom: 20px;
}
.fl-row:last-child {
  padding-bottom: 0;
}
.fl-dot {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  flex: 0 0 22px;
  display: grid;
  place-items: center;
  background: #fff;
  border: 2px solid var(--line);
  z-index: 1;
}
.fl-dot.done {
  background: var(--green);
  border-color: var(--green);
  color: #fff;
}
.fl-dot.cur {
  background: var(--navy);
  border-color: var(--navy);
  color: #fff;
}
.fl-dot :deep(.ic) {
  width: 12px;
  height: 12px;
}
.fl-row::before {
  content: '';
  position: absolute;
  left: 10px;
  top: 22px;
  bottom: 0;
  width: 2px;
  background: var(--line-2);
}
.fl-row:last-child::before {
  display: none;
}
.fl-body b {
  font-size: 13.5px;
}
.fl-body p {
  font-size: 12px;
  color: var(--muted);
  margin-top: 2px;
}
@media (max-width: 700px) {
  .pd-hero { flex-wrap: wrap; padding: 22px; gap: 16px; }
  .pd-hero > div { min-width: 0; }
  .pd-hero > div:last-child { flex-basis: 100%; }
  .pd-hero :deep(.avatar) { --av: 52px; }
  .pd-hero .pd-sub span { overflow-wrap: anywhere; }
  .pd-hero .pd-tags { flex-wrap: wrap; }
}
</style>
