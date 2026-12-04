<script setup lang="ts">
import { computed, ref } from 'vue';
import { useEventId } from '../utils/eventKey';
import { useRoute, useRouter } from 'vue-router';
import QrStageCanvas from '../components/QrStageCanvas.vue';
import { workspacePalette } from '../stores/palette';
import CameraScanner from '../components/CameraScanner.vue';
import Icon from '../components/Icon.vue';
import { scanApi } from '../api/client';
import type { Participant } from '../api/types';
import { toastError } from '../composables/toast';
import { findEvent } from '../stores/events';
import { authState } from '../stores/auth';
import { canAccessNav } from '../utils/permissions';
import { avatarClass, fmtDateTime, initials } from '../utils/format';
import BrandLogo from '../components/BrandLogo.vue';

const route = useRoute();
const router = useRouter();
const eventId = useEventId();
const ev = computed(() => findEvent(eventId.value));

type Step = 'scan' | 'manual' | 'verify' | 'success' | 'dup' | 'invalid';
const step = ref<Step>('scan');

const code = ref('');
const scannedToken = ref<string | null>(null);
const looking = ref(false);
const confirming = ref(false);
const participant = ref<Participant | null>(null);
const checkedInAt = ref('');
const errorCode = ref('');
const requestIdInput = ref('');
const reentryBusy = ref(false);

async function retryWithRequest() {
  const rid = requestIdInput.value.trim();
  if (!rid) return;
  reentryBusy.value = true;
  try {
    const res = scannedToken.value
      ? await scanApi.checkin(eventId.value, { token: scannedToken.value, method: 'QR', requestId: rid })
      : await scanApi.checkin(eventId.value, { code: participant.value?.code, method: 'MANUAL', requestId: rid });
    checkedInAt.value = res.checkedInAt;
    participant.value = res.participant;
    recent.value.unshift({ name: res.participant.name, desc: `${res.participant.code} · 重扫签到成功` });
    step.value = 'success';
  } catch (e) {
    const codeErr = (e as { code?: string }).code || 'ERROR';
    errorCode.value = codeErr;
    toastError(e);
  } finally {
    reentryBusy.value = false;
  }
}

interface RecentRow {
  name: string;
  desc: string;
}
const recent = ref<RecentRow[]>([]);

function go(s: Step) {
  step.value = s;
  if (s === 'scan') {
    code.value = '';
    participant.value = null;
    errorCode.value = '';
  }
}

async function lookup(body?: { token?: string; code?: string }) {
  const payload = body ?? { code: code.value.trim() };
  if (!payload.token && !payload.code) return;
  scannedToken.value = payload.token ?? null;
  looking.value = true;
  try {
    const res = await scanApi.lookup(eventId.value, payload);
    participant.value = res.participant;
    if (res.participant.checkedIn) {
      errorCode.value = 'ALREADY_CHECKED_IN';
      checkedInAt.value = res.participant.checkedInAt || '';
      step.value = 'dup';
    } else {
      step.value = 'verify';
    }
  } catch (e) {
    const codeErr = (e as { code?: string }).code || 'INVALID_QR';
    errorCode.value = codeErr;
    step.value = codeErr === 'ALREADY_CHECKED_IN' ? 'dup' : 'invalid';
    toastError(e);
  } finally {
    looking.value = false;
  }
}

function onDetected(text: string) {
  void lookup({ token: text });
}

function onScannerError(message: string) {
  toastError(message);
}

async function confirmCheckin() {
  if (!participant.value) return;
  confirming.value = true;
  try {
    const res = scannedToken.value
      ? await scanApi.checkin(eventId.value, { token: scannedToken.value, method: 'QR' })
      : await scanApi.checkin(eventId.value, { code: participant.value.code, method: 'MANUAL' });
    checkedInAt.value = res.checkedInAt;
    participant.value = res.participant;
    recent.value.unshift({ name: res.participant.name, desc: `${res.participant.code} · 签到成功` });
    step.value = 'success';
  } catch (e) {
    const codeErr = (e as { code?: string }).code || 'ERROR';
    errorCode.value = codeErr;
    if (codeErr === 'ALREADY_CHECKED_IN') step.value = 'dup';
    else if (codeErr === 'INVALID_QR') step.value = 'invalid';
    else step.value = 'invalid';
    toastError(e);
  } finally {
    confirming.value = false;
  }
}

function goApprovals() {
  router.push(`/events/${eventId.value}/approvals`);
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
            <h3>毕业典礼签到</h3>
            <p>{{ ev?.name || '展望未来学院 · 毕业典礼' }}</p>
            <div class="eh-mini"><span class="pill">ENTRY 签到点 #1</span><span class="pill">{{ authState.user?.displayName || '工作人员' }} · 工作人员</span></div>
          </div>
          <div class="entry-body">
            <div class="scan-box">
              <CameraScanner @detected="onDetected" @error="onScannerError"><QrStageCanvas class="workspace-scan-scene" :progress="0" label="扫码入场，开启摄像头后显示实时画面" /></CameraScanner>
              <div class="scan-hint">将毕业生的<b>二维码</b>对准取景框；识别失败可切换手动输入</div>
            </div>
            <div class="entry-actions">
              <button class="btn ghost" @click="go('manual')"><Icon name="edit" />手动输入编号</button>
              <button class="btn ghost" @click="go('manual')"><Icon name="history" />我的签到</button>
            </div>
            <div class="entry-card">
              <div class="between"><b style="font-size: 13.5px">最近签到</b><span class="fs12 muted">今日 {{ recent.length }} 人</span></div>
              <div class="feed" style="margin-top: 6px">
                <div v-for="(r, i) in recent.slice(0, 3)" :key="i" class="feed-item">
                  <span class="avatar" :class="avatarClass(r.name)" style="--av: 30px">{{ initials(r.name) }}</span>
                  <div class="f-body"><b>{{ r.name }}</b><p>{{ r.desc }}</p></div>
                  <span class="pill green" style="font-size: 10px">成功</span>
                </div>
                <div v-if="!recent.length" class="fs12 muted tc" style="padding: 10px">暂无记录</div>
              </div>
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
              <div class="fs12 muted mt8" style="line-height: 1.7">系统将按编号检索参与者资料，核对无误后确认签到。</div>
              <button class="btn gold block mt16" :disabled="looking" @click="lookup()"><Icon name="search" />{{ looking ? '查询中…' : '查询参与者' }}</button>
            </div>
            <div class="entry-card" style="background: var(--page-bg)">
              <div class="between"><b class="fs13">最近使用</b><span class="fs12 muted">编号</span></div>
              <div class="feed" style="margin-top: 8px">
                <div v-for="(r, i) in recent.slice(0, 3)" :key="i" class="feed-item">
                  <span class="avatar" :class="avatarClass(r.name)" style="--av: 30px">{{ initials(r.name) }}</span>
                  <div class="f-body"><b>{{ r.name }}</b><p>{{ r.desc }}</p></div>
                </div>
                <div v-if="!recent.length" class="fs12 muted tc" style="padding: 10px">暂无记录</div>
              </div>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">返回</button>
            <button class="big-btn gold" :disabled="looking" @click="lookup()"><Icon name="checkCircle" />查询</button>
          </div>
        </template>

        <!-- VERIFY -->
        <template v-else-if="step === 'verify'">
          <div class="entry-head" style="padding-bottom: 16px">
            <div class="eh-row"><div class="brand-mark brand-mark-sp"><BrandLogo compact inverse /></div><span class="pill" style="background: rgba(170, 186, 241, 0.16); color: var(--gold-soft)">核对中</span></div>
            <h3>确认签到信息</h3>
            <p>请核对毕业生身份无误后确认</p>
          </div>
          <div class="entry-body">
            <div class="entry-card">
              <div class="verify-head">
                <span class="avatar ring" :class="avatarClass(participant?.name)">{{ initials(participant?.name) }}</span>
                <div><b>{{ participant?.name }}</b><span>{{ participant?.college }} · {{ participant?.program || '—' }}</span></div>
              </div>
              <div class="verify-grid">
                <div class="vg"><label>公开编号</label><b>{{ participant?.code }}</b></div>
                <div class="vg"><label>座位号</label><b>{{ participant?.seatNo }}</b></div>
                <div class="vg"><label>签到轮次</label><b>第 {{ participant?.checkinRound || 1 }} 轮</b></div>
                <div class="vg"><label>当前状态</label><b style="color: var(--gold-ink)">未签到</b></div>
              </div>
            </div>
            <div class="entry-card" style="background: var(--accent-soft); border-color: var(--accent-soft); display: flex; gap: 10px; align-items: flex-start">
              <Icon name="warn" style="color: var(--gold-ink); flex: 0 0 18px; margin-top: 1px" />
              <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">确认后该毕业生将标记为「已签到」。此操作会写入审计日志，且同一二维码不可重复签到。</div>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">取消</button>
            <button class="big-btn gold" :disabled="confirming" @click="confirmCheckin"><Icon name="checkCircle" />{{ confirming ? '提交中…' : '确认签到' }}</button>
          </div>
        </template>

        <!-- SUCCESS -->
        <template v-else-if="step === 'success'">
          <div class="entry-body" style="padding-top: 56px; background: linear-gradient(180deg, #eef4ee, var(--page-bg) 40%)">
            <QrStageCanvas class="entry-success-scene" :progress="1.35" celebrate label="签到成功，凭证已核验" />
            <div class="result-hero ok">
              <div class="rh-ico"><Icon name="check" /></div>
              <h3>签到成功</h3>
              <p>欢迎你，{{ participant?.name }} · {{ participant?.college }}</p>
            </div>
            <div class="entry-card">
              <div class="verify-head">
                <span class="avatar" :class="avatarClass(participant?.name)">{{ initials(participant?.name) }}</span>
                <div><b>{{ participant?.name }}</b><span>{{ participant?.program || '—' }} · 公开编号 {{ participant?.code }}</span></div>
              </div>
              <div class="kv" style="margin-top: 12px"><span class="k">签到时间</span><span class="v">{{ fmtDateTime(checkedInAt) }}</span></div>
              <div class="kv"><span class="k">座位号</span><span class="v">{{ participant?.seatNo }}</span></div>
              <div class="kv"><span class="k">签到点</span><span class="v">ENTRY #1 · {{ ev?.venue || '签到点' }}</span></div>
            </div>
            <div class="entry-card" style="background: var(--accent-soft); border-color: var(--accent-soft); display: flex; gap: 10px; align-items: flex-start">
              <Icon name="info" style="color: var(--gold-ink); flex: 0 0 18px; margin-top: 1px" />
              <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">请前往 <b>候场席</b> 就座，舞台叫号时按工作人员引导依次登台。</div>
            </div>
          </div>
          <div class="entry-foot"><button class="big-btn primary block" @click="go('scan')"><Icon name="scan" />继续下一位签到</button></div>
        </template>

        <!-- DUPLICATE -->
        <template v-else-if="step === 'dup'">
          <div class="entry-body" style="padding-top: 56px; background: linear-gradient(180deg, var(--accent-soft), var(--page-bg) 40%)">
            <div class="result-hero dup">
              <div class="rh-ico"><Icon name="warn" /></div>
              <h3>该参与者已签到</h3>
              <p>同一二维码不可重复签到</p>
            </div>
            <div class="entry-card">
              <div class="verify-head">
                <span class="avatar" :class="avatarClass(participant?.name)">{{ initials(participant?.name) }}</span>
                <div><b>{{ participant?.name || '—' }}</b><span>{{ participant?.code }} · {{ participant?.college }}</span></div>
              </div>
              <div class="kv" style="margin-top: 12px"><span class="k">首次签到</span><span class="v">{{ checkedInAt ? fmtDateTime(checkedInAt) : '—' }}</span></div>
              <div class="kv"><span class="k">冲突码</span><span class="v mono" style="color: var(--red)">{{ errorCode || 'ALREADY_CHECKED_IN' }}</span></div>
            </div>
            <div class="entry-card" style="background: var(--accent-soft); border-color: var(--gold-soft); display: flex; gap: 10px; align-items: flex-start">
              <Icon name="info" style="color: var(--gold-ink); flex: 0 0 16px; margin-top: 1px" />
              <div class="fs12" style="color: var(--gold-ink); line-height: 1.6">如确需重扫，请由管理员在「重扫审批」中开具一次性许可（15 分钟内有效），并将许可编号填入下方。</div>
            </div>
            <div class="entry-card">
              <div class="field"><label>重扫许可编号</label><input v-model="requestIdInput" class="input mono" placeholder="粘贴管理员批准后的 requestId" /></div>
              <button class="btn gold block mt12" :disabled="reentryBusy || !requestIdInput.trim()" @click="retryWithRequest"><Icon name="checkCircle" />{{ reentryBusy ? '提交中…' : '凭许可重新签到' }}</button>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="flex: 0 0 96px; background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')">返回</button>
            <button v-if="canAccessNav('approvals', eventId)" class="big-btn gold" @click="goApprovals"><Icon name="shield" />申请重扫</button>
          </div>
        </template>

        <!-- INVALID -->
        <template v-else>
          <div class="entry-body" style="padding-top: 56px; background: linear-gradient(180deg, #f7e6e3, var(--page-bg) 40%)">
            <div class="result-hero warn">
              <div class="rh-ico"><Icon name="x" /></div>
              <h3>二维码无效</h3>
              <p>无法识别的凭证，请重新扫描或手动输入</p>
            </div>
            <div class="entry-card">
              <div class="kv"><span class="k">错误码</span><span class="v mono" style="color: var(--red)">{{ errorCode || 'INVALID_QR' }}</span></div>
              <div class="kv"><span class="k">可能原因</span><span class="v">图像模糊 / 非本场二维码</span></div>
              <div class="kv"><span class="k">处理建议</span><span class="v">核对凭证或改用编号查询</span></div>
            </div>
          </div>
          <div class="entry-foot">
            <button class="big-btn" style="background: #fff; border: 1px solid var(--line); color: var(--ink-2)" @click="go('scan')"><Icon name="scan" />重新扫描</button>
            <button class="big-btn primary" @click="go('manual')"><Icon name="edit" />手动输入</button>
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
</style>
