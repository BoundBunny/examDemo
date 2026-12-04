<script setup lang="ts">
import { computed, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute, useRouter } from 'vue-router';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import CameraScanner from '../components/CameraScanner.vue';
import { workspacePalette } from '../stores/palette';
import Icon from '../components/Icon.vue';
import { scanApi, stageApi } from '../api/client';
import type { Participant } from '../api/types';
import { toastError } from '../composables/toast';
import { findEvent } from '../stores/events';
import { authState } from '../stores/auth';
import { canAccessNav } from '../utils/permissions';
import { avatarClass, fmtTime, initials } from '../utils/format';
import BrandLogo from '../components/BrandLogo.vue';

const route = useRoute();
const router = useRouter();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));

type Step = 'scan' | 'manual' | 'verify' | 'success' | 'error';
const step = ref<Step>('scan');

const code = ref('');
const looking = ref(false);
const enqueuing = ref(false);
const participant = ref<Participant | null>(null);
const errorCode = ref('');
const errorMessage = ref('');
const queueResult = ref<{ position: number; joinedAt: string } | null>(null);
const reentryRequestId = ref('');

function go(s: Step) {
  step.value = s;
  if (s === 'scan') {
    code.value = '';
    participant.value = null;
    errorCode.value = '';
    errorMessage.value = '';
    queueResult.value = null;
    reentryRequestId.value = '';
  }
}

async function lookup(body?: { token?: string; code?: string }) {
  const payload = body ?? { code: code.value.trim() };
  if (!payload.token && !payload.code) return;
  looking.value = true;
  try {
    const res = await scanApi.lookup(eventId.value, payload);
    participant.value = res.participant;
    step.value = 'verify';
  } catch (e) {
    errorCode.value = (e as { code?: string }).code || 'INVALID_QR';
    errorMessage.value = (e as Error).message || '未找到该参与者';
    step.value = 'error';
    toastError(e);
  } finally {
    looking.value = false;
  }
}

async function doEnqueue() {
  if (!participant.value) return;
  enqueuing.value = true;
  try {
    const body: { code?: string; requestId?: string } = { code: participant.value.code };
    if (reentryRequestId.value.trim()) body.requestId = reentryRequestId.value.trim();
    const res = await stageApi.enqueue(eventId.value, body);
    queueResult.value = { position: res.position, joinedAt: new Date().toISOString() };
    step.value = 'success';
  } catch (e) {
    errorCode.value = (e as { code?: string }).code || 'ERROR';
    errorMessage.value = (e as Error).message || '无法加入队列';
    step.value = 'error';
    toastError(e);
  } finally {
    enqueuing.value = false;
  }
}

function goCheckin() {
  router.push(`/events/${eventId.value}/entry`);
}
</script>

<template>
  <div class="mobile-stage workspace-theme" :data-palette="workspacePalette">
    <div class="phone">
      <div class="notch"></div>
      <div class="phone-screen">
        <!-- SCAN -->
        <template v-if="step === 'scan'">
          <div class="entry-head">
            <div class="eh-row"><div class="brand-mark brand-mark-sp"><BrandLogo compact inverse /></div><span class="pill" style="background: rgba(111, 207, 151, 0.16); color: #8fe3af"><span class="dot"></span>已连接</span></div>
            <h3>舞台入队</h3>
            <p>{{ ev?.name || '展望未来学院 · 2024 届 · 主舞台' }}</p>
            <div class="eh-mini"><span class="pill">STAGE 入队点</span><span class="pill">{{ authState.user?.displayName || '舞台工作人员' }}</span></div>
          </div>
          <div class="entry-body">
            <div class="scan-box">
              <CameraScanner @detected="text => lookup({ token: text })" @error="message => toastError(message)"><QrStageCanvas class="workspace-scan-scene" :progress="0" label="扫描已签到参与者的二维码，核对后加入候场" /></CameraScanner>
              <div class="scan-hint">扫描参与者的<b>同一个签到二维码</b>，核对后入队</div>
            </div>
            <div class="entry-actions">
              <button class="btn ghost" @click="go('manual')"><Icon name="edit" />手动输入编号</button>
              <button class="btn ghost" @click="go('manual')"><Icon name="list" />查看队列</button>
            </div>
            <div class="entry-card" style="background: var(--accent-soft); border-color: var(--gold-soft); display: flex; gap: 10px; align-items: flex-start">
              <Icon name="info" style="color: var(--gold-ink); flex: 0 0 16px; margin-top: 1px" />
              <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">仅<strong>已签到</strong>的参与者可加入候场队列；同一参与者不可重复入队。</div>
            </div>
          </div>
          <div class="entry-foot"><button class="big-btn gold block" @click="go('manual')"><Icon name="scan" />开始扫码 / 输入编号</button></div>
        </template>

        <!-- MANUAL -->
        <template v-else-if="step === 'manual'">
          <div class="entry-head" style="padding-bottom: 18px">
            <div class="eh-row"><div class="brand-mark brand-mark-sp"><BrandLogo compact inverse /></div><span class="pill" style="background: rgba(111, 207, 151, 0.16); color: #8fe3af"><span class="dot"></span>已连接</span></div>
            <h3>手动输入编号</h3>
            <p>二维码模糊时，可输入参与者公开编号</p>
          </div>
          <div class="entry-body">
            <div class="entry-card">
              <div class="field"><label>参与者编号</label><input v-model="code" class="input mono" placeholder="如 G2024-0003" @keyup.enter="lookup()" /></div>
              <div class="fs12 muted mt8" style="line-height: 1.7">系统将按编号检索参与者资料，核对无误后加入队列。</div>
              <button class="btn gold block mt16" :disabled="looking" @click="lookup()"><Icon name="search" />{{ looking ? '查询中…' : '查询参与者' }}</button>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">返回</button>
            <button class="big-btn gold" :disabled="looking" @click="lookup()"><Icon name="search" />查询</button>
          </div>
        </template>

        <!-- VERIFY -->
        <template v-else-if="step === 'verify'">
          <div class="entry-head" style="padding-bottom: 16px">
            <div class="eh-row"><div class="brand-mark brand-mark-sp"><BrandLogo compact inverse /></div><span class="pill" style="background: rgba(170, 186, 241, 0.16); color: var(--gold-soft)">核对中</span></div>
            <h3>确认入队信息</h3>
            <p>{{ participant?.checkedIn ? '已签到，可加入候场队列' : '该参与者尚未签到' }}</p>
          </div>
          <div class="entry-body">
            <div class="entry-card">
              <div class="verify-head">
                <span class="avatar" :class="avatarClass(participant?.name)">{{ initials(participant?.name) }}</span>
                <div><b>{{ participant?.name }}</b><span>{{ participant?.college }} · {{ participant?.program || '—' }}</span></div>
              </div>
              <div class="verify-grid">
                <div class="vg"><label>公开编号</label><b>{{ participant?.code }}</b></div>
                <div class="vg"><label>座位号</label><b>{{ participant?.seatNo }}</b></div>
                <div class="vg"><label>签到状态</label><b :style="{ color: participant?.checkedIn ? 'var(--green)' : 'var(--red)' }">{{ participant?.checkedIn ? '已签到' : '未签到' }}</b></div>
                <div class="vg"><label>入队状态</label><b>{{ participant?.stageStatus === 'NOT_QUEUED' ? '未入队' : participant?.stageStatus }}</b></div>
              </div>
            </div>
            <div
              class="entry-card"
              :style="participant?.checkedIn ? 'background:#EEF4EE;border-color:#D5E4D8' : 'background:var(--accent-soft);border-color:var(--accent-soft)'"
              style="display: flex; gap: 10px; align-items: flex-start"
            >
              <Icon :name="participant?.checkedIn ? 'checkCircle' : 'warn'" :style="{ color: participant?.checkedIn ? '#3c6a4b' : 'var(--gold-ink)', flex: '0 0 16px', marginTop: '1px' }" />
              <div class="fs12" :style="{ color: participant?.checkedIn ? '#3c6a4b' : 'var(--gold-ink)', lineHeight: 1.6 }">
                <template v-if="participant?.checkedIn">确认后将按当前时间加入队列末尾。</template>
                <template v-else>请先前往签到台完成签到后再入队。</template>
              </div>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">取消</button>
            <button class="big-btn gold" :disabled="enqueuing" @click="doEnqueue"><Icon name="play" />{{ enqueuing ? '入队中…' : '加入队列' }}</button>
          </div>
        </template>

        <!-- SUCCESS -->
        <template v-else-if="step === 'success'">
          <div class="entry-body" style="padding-top: 56px; background: linear-gradient(180deg, #eef4ee, var(--page-bg) 40%)">
            <QrStageCanvas class="entry-success-scene" :progress="2" celebrate label="已加入舞台候场队列" />
            <div class="result-hero ok">
              <div class="rh-ico"><Icon name="check" /></div>
              <h3>已加入队列</h3>
              <p>{{ participant?.name }} · 请前往候场席就座</p>
            </div>
            <div class="entry-card">
              <div class="verify-head">
                <span class="avatar" :class="avatarClass(participant?.name)">{{ initials(participant?.name) }}</span>
                <div><b>{{ participant?.name }}</b><span>公开编号 {{ participant?.code }}</span></div>
              </div>
              <div class="kv" style="margin-top: 12px"><span class="k">队列序号</span><span class="v">#{{ queueResult?.position ?? '—' }}</span></div>
              <div class="kv"><span class="k">前方人数</span><span class="v">{{ queueResult ? Math.max(0, queueResult.position - 1) : '—' }} 人</span></div>
              <div class="kv"><span class="k">入队时间</span><span class="v">{{ queueResult ? fmtTime(queueResult.joinedAt) : '—' }}</span></div>
            </div>
            <div class="entry-card" style="background: var(--accent-soft); border-color: var(--gold-soft); display: flex; gap: 10px; align-items: flex-start">
              <Icon name="info" style="color: var(--gold-ink); flex: 0 0 16px; margin-top: 1px" />
              <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">队列按加入时间排列，舞台工作人员叫号后依次登台。</div>
            </div>
          </div>
          <div class="entry-foot"><button class="big-btn primary block" @click="go('scan')"><Icon name="scan" />继续下一位入队</button></div>
        </template>

        <!-- ERROR -->
        <template v-else>
          <div class="entry-body" style="padding-top: 56px; background: linear-gradient(180deg, #f7e6e3, var(--page-bg) 40%)">
            <div class="result-hero warn">
              <div class="rh-ico"><Icon name="x" /></div>
              <h3>无法加入队列</h3>
              <p>{{ errorMessage || '该参与者不满足入队条件' }}</p>
            </div>
            <div class="entry-card">
              <div class="verify-head" v-if="participant">
                <span class="avatar" :class="avatarClass(participant.name)">{{ initials(participant.name) }}</span>
                <div><b>{{ participant.name }}</b><span>{{ participant.code }} · {{ participant.college }}</span></div>
              </div>
              <div class="kv" style="margin-top: 12px"><span class="k">签到状态</span><span class="v" style="color: var(--red)">{{ participant?.checkedIn ? '已签到' : '未签到' }}</span></div>
              <div class="kv"><span class="k">冲突码</span><span class="v mono" style="color: var(--red)">{{ errorCode }}</span></div>
              <div class="kv"><span class="k">处理建议</span><span class="v">请先到签到台完成签到</span></div>
            </div>
            <div class="entry-card" style="background: var(--page-bg)">
              <div class="fs12 fw6 mb8">其他拦截情形</div>
              <div class="code-list">
                <div class="code-row"><span>重复加入队列</span><code>ALREADY_QUEUED</code></div>
                <div class="code-row"><span>已完成上台流程</span><code>ALREADY_DONE</code></div>
                <div class="code-row"><span>需重扫审批</span><code>RESCAN_APPROVAL_REQUIRED</code></div>
              </div>
            </div>
            <div class="entry-card">
              <div class="field"><label>重扫许可编号</label><input v-model="reentryRequestId" class="input mono" placeholder="已完成上台/在台者需管理员批准后可重新入队" /></div>
              <button class="btn gold block mt12" :disabled="enqueuing || !reentryRequestId.trim()" @click="doEnqueue"><Icon name="checkCircle" />{{ enqueuing ? '提交中…' : '凭许可重新入队' }}</button>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">返回</button>
            <button v-if="canAccessNav('checkin', eventId)" class="big-btn gold" @click="goCheckin"><Icon name="scan" />前往签到台</button>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<style scoped>
.mobile-stage {
  min-height: 100vh;
  display: flex;
  align-items: flex-start;
  justify-content: center;
  padding: 24px 16px 48px;
  background: var(--bg-2, var(--page-bg));
}
.code-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 10px;
}
.code-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  font-size: 12px;
}
.code-row code {
  font-family: var(--mono, monospace);
  background: var(--page-bg);
  color: var(--gold-ink);
  padding: 2px 7px;
  border-radius: 6px;
  font-size: 11px;
}
</style>
